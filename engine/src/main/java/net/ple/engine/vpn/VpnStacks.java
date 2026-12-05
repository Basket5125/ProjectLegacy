package net.ple.engine.vpn;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.vpn.SocketProtector;
import net.ple.engine.core.vpn.VpnStack;

/**
 * Creates the userspace stack from {@code engine-core} (ADR-0014): {@code UserspaceVpnStack}, which relays pool
 * address {@code 10.112.a.b} to its loopback mirror {@code 127.80.a.b} so the engine's host map keeps working.
 * Looked up by name so this module builds independently of the stack's development; R8 keeps the constructor
 * (consumer-rules.pro).
 */
final class VpnStacks {

    static final String IMPLEMENTATION = "net.ple.engine.core.vpn.UserspaceVpnStack";

    private VpnStacks() {
    }

    static VpnStack create(InputStream tunIn, OutputStream tunOut, SocketProtector protector, EngineLog log) {
        try {
            Class<?> c = Class.forName(IMPLEMENTATION);
            return (VpnStack) c.getConstructor(InputStream.class, OutputStream.class, SocketProtector.class,
                    EngineLog.class).newInstance(tunIn, tunOut, protector, log);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("VPN stack missing from this build: " + IMPLEMENTATION, e);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("VPN stack has an unexpected constructor", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new IllegalStateException("VPN stack failed to start: " + cause, cause);
        } catch (InstantiationException e) {
            throw new IllegalStateException("cannot create the VPN stack", e);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("cannot create the VPN stack", e);
        }
    }
}
