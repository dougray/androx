// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLSocket;
import org.androx.identity.NodeTls;

/**
 * Real-socket transport: one framed request and one framed reply per connection.
 * Bounded on every side: connection cap, per-read timeout, and an overall
 * deadline of three timeouts so a client that dribbles bytes cannot hold a slot.
 * With a {@link NodeTls} every connection is TLS 1.3 pinned to the peer's node id; without one the traffic is
 * plain (signed by the protocol but not encrypted), which only tests use.
 */
public final class TcpNetwork implements Network {
    private static final int DEFAULT_PER_SOURCE = 120; // generous: a node polls a few peers every few seconds
    private static final long DEFAULT_WINDOW_MILLIS = 10_000;
    private final Semaphore permits;
    private final int ioTimeoutMillis;
    private final NodeTls tls;
    private final SourceLimiter limiter;
    private final List<ServerSocket> servers = new CopyOnWriteArrayList<>();
    private final java.util.Set<Socket> open = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = Executors.newCachedThreadPool(daemon("androx-tcp"));
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(daemon("androx-watchdog"));

    public TcpNetwork(int maxConnections, int ioTimeoutMillis) {
        this(maxConnections, ioTimeoutMillis, null);
    }

    /** @param tls when not null, every connection (in and out) is TLS 1.3 */
    public TcpNetwork(int maxConnections, int ioTimeoutMillis, NodeTls tls) {
        this(maxConnections, ioTimeoutMillis, tls, DEFAULT_PER_SOURCE, DEFAULT_WINDOW_MILLIS);
    }

    /**
     * @param perSource most connections one source address may open per window; more are closed before anything is read
     */
    public TcpNetwork(int maxConnections, int ioTimeoutMillis, NodeTls tls, int perSource, long windowMillis) {
        if (maxConnections < 1 || ioTimeoutMillis < 1) throw new IllegalArgumentException("limits must be positive");
        this.permits = new Semaphore(maxConnections);
        this.ioTimeoutMillis = ioTimeoutMillis;
        this.tls = tls;
        this.limiter = new SourceLimiter(java.time.Clock.systemUTC(), perSource, windowMillis, 1024);
    }

    @Override
    public String register(String address, Endpoint endpoint) {
        String[] hp = hostPort(address);
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(hp[0], Integer.parseInt(hp[1])));
            servers.add(ss);
            workers.execute(() -> acceptLoop(ss, endpoint));
            return hp[0] + ":" + ss.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("cannot listen on " + address, e);
        }
    }

    @Override
    public Endpoint connect(String address) {
        String[] hp = hostPort(address);
        int port = Integer.parseInt(hp[1]);
        return message -> {
            try (Socket s = new Socket()) {
                ScheduledFuture<?> deadline = watchdog.schedule(() -> closeQuietly(s), 3L * ioTimeoutMillis, TimeUnit.MILLISECONDS);
                try {
                    s.connect(new InetSocketAddress(hp[0], port), ioTimeoutMillis);
                    s.setSoTimeout(ioTimeoutMillis);
                    Socket io = s;
                    if (tls != null) {
                        SSLSocket ssl = tls.client(s, address);
                        ssl.startHandshake(); // fails closed if the peer is not the pinned node
                        io = ssl;
                    }
                    FrameCodec.write(io.getOutputStream(), message);
                    return FrameCodec.read(io.getInputStream());
                } finally {
                    deadline.cancel(false);
                }
            } catch (IOException e) {
                throw new IllegalStateException("cannot reach " + address, e); // detail stays in the cause, not the message
            }
        };
    }

    @Override
    public void close() {
        for (ServerSocket ss : servers) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
        for (Socket s : open) closeQuietly(s); // in-flight connections end now, not at their own deadlines
        workers.shutdownNow();
        watchdog.shutdownNow();
    }

    private void acceptLoop(ServerSocket ss, Endpoint endpoint) {
        while (!ss.isClosed()) {
            Socket s;
            try {
                s = ss.accept();
            } catch (IOException e) {
                return;
            }
            if (!limiter.allow(String.valueOf(s.getInetAddress()))) {
                closeQuietly(s); // too many connections from this source: dropped before any work is done
                continue;
            }
            if (!permits.tryAcquire()) {
                closeQuietly(s);
                continue;
            }
            open.add(s);
            try {
                workers.execute(() -> serve(s, endpoint));
            } catch (RuntimeException e) { // pool shut down
                open.remove(s);
                closeQuietly(s);
                permits.release();
                return;
            }
        }
    }

    private void serve(Socket s, Endpoint endpoint) {
        ScheduledFuture<?> deadline = null;
        Socket toClose = s;
        try {
            deadline = watchdog.schedule(() -> closeQuietly(s), 3L * ioTimeoutMillis, TimeUnit.MILLISECONDS);
            s.setSoTimeout(ioTimeoutMillis);
            Socket io = s;
            if (tls != null) {
                SSLSocket ssl = tls.server(s);
                toClose = ssl; // closing the TLS socket also frees its native state and closes the connection
                ssl.startHandshake();
                io = ssl;
            }
            byte[] request = FrameCodec.read(io.getInputStream());
            FrameCodec.write(io.getOutputStream(), endpoint.request(request));
        } catch (IOException | RuntimeException e) {
            // a misbehaving client just loses its connection
        } finally {
            if (deadline != null) deadline.cancel(false);
            open.remove(s);
            closeQuietly(toClose);
            closeQuietly(s);
            permits.release();
        }
    }

    /** Whether a typed address looks like host:port with a usable port, without connecting to it. */
    public static boolean isHostPort(String address) {
        if (address == null || !address.matches("[A-Za-z0-9._:\\[\\]-]{1,128}")) return false;
        try {
            return !hostPort(address)[1].equals("0");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String[] hostPort(String address) {
        int i = address == null ? -1 : address.lastIndexOf(':');
        if (i <= 0 || i == address.length() - 1) throw new IllegalArgumentException("address must be host:port");
        String host = address.substring(0, i);
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        int port;
        try {
            port = Integer.parseInt(address.substring(i + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("bad port in " + address);
        }
        if (port < 0 || port > 65535) throw new IllegalArgumentException("bad port in " + address);
        return new String[] {host, Integer.toString(port)};
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    private static ThreadFactory daemon(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
    }
}
