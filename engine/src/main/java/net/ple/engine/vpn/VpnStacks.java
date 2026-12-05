package net.ple.engine.vpn;

import java.io.InputStream;
import java.io.OutputStream;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.vpn.SocketProtector;
import net.ple.engine.core.vpn.VpnStack;

/** Creates the userspace stack from {@code engine-core} (ADR-0014). */
final class VpnStacks {

    private VpnStacks() {
    }

    static VpnStack create(InputStream tunIn, OutputStream tunOut, SocketProtector protector, EngineLog log) {
        throw new UnsupportedOperationException("VpnStack implementation not merged yet (Phase 5 fork V1)");
    }
}
