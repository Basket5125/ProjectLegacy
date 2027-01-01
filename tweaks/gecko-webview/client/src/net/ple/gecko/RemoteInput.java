package net.ple.gecko;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

/** The keyboard's line to the text field of the page, which lives in the engine. Each call waits for its answer. */
final class RemoteInput extends BaseInputConnection {
    private final GeckoProvider page;

    private RemoteInput(GeckoProvider page) {
        super(page.view(), true);
        this.page = page;
    }

    static InputConnection create(GeckoProvider page, EditorInfo info) {
        Bundle r = page.ime("create", new Bundle());
        EditorInfo from = r == null ? null : (EditorInfo) r.getParcelable("info");
        if (from == null) {
            return null;
        }
        info.inputType = from.inputType;
        info.imeOptions = from.imeOptions;
        info.actionLabel = from.actionLabel;
        info.actionId = from.actionId;
        info.initialSelStart = from.initialSelStart;
        info.initialSelEnd = from.initialSelEnd;
        info.initialCapsMode = from.initialCapsMode;
        return new RemoteInput(page);
    }

    private Bundle ask(String op, CharSequence text, int a, int b) {
        Bundle m = new Bundle();
        m.putCharSequence("text", text);
        m.putInt("a", a);
        m.putInt("b", b);
        Bundle r = page.ime(op, m);
        return r == null ? Bundle.EMPTY : r;
    }

    private boolean tell(String op, CharSequence text, int a, int b) {
        return ask(op, text, a, b).getBoolean("ok");
    }

    @Override
    public CharSequence getTextBeforeCursor(int n, int flags) {
        return ask("before", null, n, flags).getCharSequence("text");
    }

    @Override
    public CharSequence getTextAfterCursor(int n, int flags) {
        return ask("after", null, n, flags).getCharSequence("text");
    }

    @Override
    public CharSequence getSelectedText(int flags) {
        return ask("selected", null, flags, 0).getCharSequence("text");
    }

    @Override
    public int getCursorCapsMode(int modes) {
        return ask("caps", null, modes, 0).getInt("n");
    }

    @Override
    public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
        Bundle m = new Bundle();
        m.putParcelable("request", request);
        m.putInt("a", flags);
        Bundle r = page.ime("extract", m);
        return r == null ? null : (ExtractedText) r.getParcelable("extracted");
    }

    @Override
    public boolean deleteSurroundingText(int before, int after) {
        return tell("delete", null, before, after);
    }

    @Override
    public boolean setComposingText(CharSequence text, int cursor) {
        return tell("compose", text, cursor, 0);
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        return tell("region", null, start, end);
    }

    @Override
    public boolean finishComposingText() {
        return tell("finish", null, 0, 0);
    }

    @Override
    public boolean commitText(CharSequence text, int cursor) {
        return tell("commit", text, cursor, 0);
    }

    @Override
    public boolean setSelection(int start, int end) {
        return tell("select", null, start, end);
    }

    @Override
    public boolean performEditorAction(int action) {
        return tell("action", null, action, 0);
    }

    @Override
    public boolean performContextMenuAction(int id) {
        return tell("menu", null, id, 0);
    }

    @Override
    public boolean beginBatchEdit() {
        return tell("begin", null, 0, 0);
    }

    @Override
    public boolean endBatchEdit() {
        return tell("end", null, 0, 0);
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        Bundle m = new Bundle();
        m.putParcelable("event", event);
        Bundle r = page.ime("key", m);
        return r != null && r.getBoolean("ok");
    }
}
