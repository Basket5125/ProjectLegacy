package net.ple.engine.core.vpn;

import java.net.DatagramSocket;
import java.net.Socket;

/** Excludes the engine's own sockets from the VPN ({@code VpnService.protect}), so they do not loop back into it. */
public interface SocketProtector {

    boolean protect(Socket socket);

    boolean protect(DatagramSocket socket);
}
