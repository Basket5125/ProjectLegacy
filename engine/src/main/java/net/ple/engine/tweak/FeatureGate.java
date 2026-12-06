package net.ple.engine.tweak;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.ple.engine.log.EngineLogImpl;
import net.ple.format.manifest.Feature;
import net.ple.format.manifest.Manifest;
import net.ple.root.CommandResult;
import net.ple.root.RootShell;
import net.ple.root.RootShellException;
import net.ple.sdk.RootAccess;

/**
 * Which optional features of one loaded tweak are enabled, and the scoped root access they get (ADR-0015).
 * Decided by the engine when the tweak is loaded; a toggle or capability change reloads the tweak.
 */
public final class FeatureGate {

    /** Supplies the engine's root shell; only called for enabled root features. */
    public interface ShellSupplier {
        RootShell shell() throws RootShellException;
    }

    /** Gate with every feature disabled (no root). */
    public static final FeatureGate NONE = new FeatureGate(Collections.<String>emptySet(), null);

    private final Set<String> enabled;
    private final ShellSupplier shells;

    public FeatureGate(Set<String> enabled, ShellSupplier shells) {
        this.enabled = Collections.unmodifiableSet(new HashSet<String>(enabled));
        this.shells = shells;
    }

    public boolean isEnabled(String featureId) {
        return featureId != null && enabled.contains(featureId);
    }

    public Set<String> enabled() {
        return enabled;
    }

    /** Capabilities the enabled features need (added to what the engine sets up). */
    public Set<String> requiredCapabilities(Manifest m) {
        Set<String> out = new HashSet<String>();
        for (Feature f : m.features()) {
            if (enabled.contains(f.id())) {
                out.addAll(f.requires());
            }
        }
        return out;
    }

    /** Root access for an enabled feature that declares {@code root}; otherwise {@code null}. */
    RootAccess root(Manifest m, String featureId, EngineLogImpl log) {
        Feature f = m.feature(featureId);
        if (f == null || !f.requiresRoot() || !isEnabled(featureId) || shells == null) {
            return null;
        }
        return new ScopedRoot(m.id(), featureId, shells, log);
    }

    /** Runs commands in the engine's su session; every command is logged under the tweak (masked). */
    static final class ScopedRoot implements RootAccess {
        private final String tweakId;
        private final String featureId;
        private final ShellSupplier shells;
        private final EngineLogImpl log;

        ScopedRoot(String tweakId, String featureId, ShellSupplier shells, EngineLogImpl log) {
            this.tweakId = tweakId;
            this.featureId = featureId;
            this.shells = shells;
            this.log = log;
        }

        @Override
        public Result run(String command, long timeoutMillis) throws IOException {
            if (command == null || command.length() == 0) {
                throw new IllegalArgumentException("command must not be empty");
            }
            long timeout = timeoutMillis <= 0 ? 30000 : Math.min(timeoutMillis, 120000);
            log.info(tweakId, "root [" + featureId + "]: " + command);
            try {
                CommandResult r = shells.shell().run(command, timeout);
                if (r.exitCode() != 0) {
                    log.warn(tweakId, "root [" + featureId + "] exit " + r.exitCode() + ": " + r.stderrText(), null);
                }
                return new Result(r.exitCode(), join(r.stdout()), r.stderrText());
            } catch (RootShellException e) {
                log.warn(tweakId, "root [" + featureId + "] failed: " + e.getMessage(), null);
                throw new IOException("root command failed: " + e.getMessage());
            }
        }

        private static String join(List<String> lines) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0) {
                    sb.append('\n');
                }
                sb.append(lines.get(i));
            }
            return sb.toString();
        }
    }
}
