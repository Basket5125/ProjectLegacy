import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import com.android.build.api.instrumentation.InstrumentationParameters;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Corrects the Java part of the engine library while the app is built, so the engine itself does
 * not have to be built again. Two things are used there without a check of the Android version:
 * AccessibilityNodeInfo.setInputType() came with Android 4.4; on 4.1-4.3 the browser crashed when
 * a screen reader met a password box. EditorInfo.contentMimeTypes came with Android 7.1; before
 * that the browser crashed when an editable part of a page (contenteditable) got the focus.
 * MediaCodecInfo.getCapabilitiesForType() is replaced for another reason: the engine asks every
 * codec at start, and on some devices with Android 4.1 that crashes in the system's native code.
 * The answers of HardwareCodecCapabilityUtils are kept: asking took 4.5 of the 6 seconds that the
 * engine needed to start on a Galaxy S4.
 */
public abstract class EngineFixes
        implements AsmClassVisitorFactory<InstrumentationParameters.None> {

    private static final String NODE = "android/view/accessibility/AccessibilityNodeInfo";
    private static final String EDITOR = "android/view/inputmethod/EditorInfo";
    private static final String CODEC = "android/media/MediaCodecInfo";
    private static final String COMPAT = "net/ple/webview/EngineCompat";

    @Override
    public boolean isInstrumentable(ClassData classData) {
        final String name = classData.getClassName();
        return "org.mozilla.geckoview.SessionAccessibility$NativeProvider".equals(name)
                || "org.mozilla.geckoview.GeckoEditable".equals(name)
                || "org.mozilla.gecko.util.HardwareCodecCapabilityUtils".equals(name);
    }

    @Override
    public ClassVisitor createClassVisitor(ClassContext context, ClassVisitor next) {
        final int api = getInstrumentationContext().getApiVersion().get();
        return new ClassVisitor(api, next) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                final boolean list = "()[Ljava/lang/String;".equals(descriptor)
                        && ("getDecoderSupportedMimeTypes".equals(name)
                        || "getSupportedMimeTypesWithAccelInfo".equals(name));
                final boolean question = "getHWCodecCapability".equals(name)
                        && "(Ljava/lang/String;Z)Z".equals(descriptor);
                return new MethodVisitor(api,
                        super.visitMethod(access, name, descriptor, signature, exceptions)) {
                    /** Starts with "if the answer is known, return it". */
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        final Label unknown = new Label();
                        if (list) {
                            super.visitLdcInsn(name);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, "knownList",
                                    "(Ljava/lang/String;)[Ljava/lang/String;", false);
                            super.visitInsn(Opcodes.DUP);
                            super.visitJumpInsn(Opcodes.IFNULL, unknown);
                            super.visitInsn(Opcodes.ARETURN);
                            super.visitLabel(unknown);
                            super.visitInsn(Opcodes.POP);
                        } else if (question) {
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitVarInsn(Opcodes.ILOAD, 1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, "known",
                                    "(Ljava/lang/String;Z)I", false);
                            super.visitInsn(Opcodes.DUP);
                            super.visitJumpInsn(Opcodes.IFLT, unknown);
                            // Dalvik takes no number for an answer that is yes or no.
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, "yes", "(I)Z",
                                    false);
                            super.visitInsn(Opcodes.IRETURN);
                            super.visitLabel(unknown);
                            super.visitInsn(Opcodes.POP);
                        }
                    }

                    @Override
                    public void visitInsn(int opcode) {
                        if (list && opcode == Opcodes.ARETURN) {
                            super.visitLdcInsn(name);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, "keep",
                                    "([Ljava/lang/String;Ljava/lang/String;)[Ljava/lang/String;",
                                    false);
                        } else if (question && opcode == Opcodes.IRETURN) {
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitVarInsn(Opcodes.ILOAD, 1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, "keep",
                                    "(ZLjava/lang/String;Z)Z", false);
                        }
                        super.visitInsn(opcode);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String method,
                            String type, boolean isInterface) {
                        if (NODE.equals(owner) && "setInputType".equals(method)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT, "setInputType",
                                    "(L" + NODE + ";I)V", false);
                        } else if (CODEC.equals(owner)
                                && "getCapabilitiesForType".equals(method)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT,
                                    "getCapabilitiesForType",
                                    type.replace("(", "(L" + CODEC + ";"), false);
                        } else {
                            super.visitMethodInsn(opcode, owner, method, type, isInterface);
                        }
                    }

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String field,
                            String type) {
                        if (opcode == Opcodes.PUTFIELD && EDITOR.equals(owner)
                                && "contentMimeTypes".equals(field)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COMPAT,
                                    "setContentMimeTypes", "(L" + EDITOR + ";" + type + ")V",
                                    false);
                        } else {
                            super.visitFieldInsn(opcode, owner, field, type);
                        }
                    }
                };
            }
        };
    }
}
