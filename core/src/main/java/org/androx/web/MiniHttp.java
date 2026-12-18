// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * A deliberately tiny, strict HTTP/1.1 server (Android has no built-in one and we take no
 * third-party code). GET and POST only, one request per connection, no chunking, no
 * keep-alive. Limits: 8 KB of headers, 4 KB body, per-read timeout, an overall deadline,
 * and a connection cap. Anything off gets a plain error and the connection is closed.
 */
public final class MiniHttp implements AutoCloseable {
    static final int MAX_HEADER_BYTES = 8192;
    static final int MAX_BODY_BYTES = 4096;
    private static final int MAX_HEADERS = 50;
    private static final int MAX_TARGET = 2048;

    public record Request(String method, String path, String query, Map<String, String> headers, byte[] body) {}

    public record Response(int status, Map<String, String> headers, byte[] body) {
        public Response {
            headers = Map.copyOf(headers);
            for (Map.Entry<String, String> h : headers.entrySet()) {
                if (!h.getKey().matches("[A-Za-z0-9-]{1,64}") || !h.getValue().matches("[\\x20-\\x7E]{0,1024}")) {
                    throw new IllegalArgumentException("bad header");
                }
            }
            body = body.clone();
        }

        public static Response text(int status, String contentType, String body) {
            return new Response(status, Map.of("Content-Type", contentType), body.getBytes(StandardCharsets.UTF_8));
        }
    }

    @FunctionalInterface
    public interface Handler {
        Response handle(Request request);
    }

    private final ServerSocket server;
    private final Handler handler;
    private final int timeoutMillis;
    private final Semaphore permits;
    private final java.util.Set<Socket> open = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = Executors.newCachedThreadPool(daemon("androx-http"));
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(daemon("androx-http-watchdog"));

    public MiniHttp(String host, int port, Handler handler, int maxConnections, int timeoutMillis) {
        this.handler = handler;
        this.timeoutMillis = timeoutMillis;
        this.permits = new Semaphore(maxConnections);
        try {
            this.server = new ServerSocket();
            server.bind(new InetSocketAddress(InetAddress.getByName(host), port));
        } catch (IOException e) {
            throw new IllegalStateException("cannot listen on " + host + ":" + port, e);
        }
        Thread t = new Thread(this::acceptLoop, "androx-http-accept");
        t.setDaemon(true);
        t.start();
    }

    private static java.util.concurrent.ThreadFactory daemon(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
    }

    public int port() {
        return server.getLocalPort();
    }

    @Override
    public void close() {
        try {
            server.close();
        } catch (IOException ignored) {
            // closing
        }
        for (Socket s : open) closeQuietly(s); // in-flight connections end now, not at their own deadlines
        workers.shutdownNow();
        watchdog.shutdownNow();
    }

    private void acceptLoop() {
        while (!server.isClosed()) {
            Socket s;
            try {
                s = server.accept();
            } catch (IOException e) {
                return;
            }
            if (!permits.tryAcquire()) {
                closeQuietly(s);
                continue;
            }
            open.add(s);
            try {
                workers.execute(() -> serve(s));
            } catch (RuntimeException e) {
                open.remove(s);
                closeQuietly(s);
                permits.release();
                return;
            }
        }
    }

    private void serve(Socket s) {
        java.util.concurrent.ScheduledFuture<?> deadline = null;
        try {
            deadline = watchdog.schedule(() -> closeQuietly(s), 3L * timeoutMillis, TimeUnit.MILLISECONDS);
            s.setSoTimeout(timeoutMillis);
            Response r;
            try {
                Request req = readRequest(s.getInputStream());
                try {
                    r = handler.handle(req);
                } catch (RuntimeException e) {
                    r = error(500);
                }
            } catch (HttpError e) {
                r = error(e.status);
            }
            write(s.getOutputStream(), r);
            s.shutdownOutput();
            drain(s.getInputStream());
        } catch (IOException e) {
            // slow, broken or hostile client: just drop it
        } finally {
            if (deadline != null) deadline.cancel(false);
            open.remove(s);
            closeQuietly(s);
            permits.release();
        }
    }

    private static final class HttpError extends Exception {
        private static final long serialVersionUID = 1L;
        final int status;

        HttpError(int status) {
            super(null, null, false, false);
            this.status = status;
        }
    }

    private static Request readRequest(InputStream in) throws IOException, HttpError {
        byte[] head = readHead(in);
        String text = new String(head, StandardCharsets.ISO_8859_1);
        String[] lines = text.split("\r\n", -1);
        String[] rl = lines[0].split(" ", -1);
        if (rl.length != 3) throw new HttpError(400);
        String method = rl[0];
        String target = rl[1];
        if (!rl[2].equals("HTTP/1.1") && !rl[2].equals("HTTP/1.0")) throw new HttpError(400);
        if (!method.matches("[A-Z]{1,10}")) throw new HttpError(400);
        if (target.length() > MAX_TARGET || !target.startsWith("/") || !target.matches("[\\x21-\\x7E]+")) {
            throw new HttpError(400);
        }
        if (!method.equals("GET") && !method.equals("POST")) throw new HttpError(405);
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i];
            if (l.isEmpty()) continue;
            if (headers.size() >= MAX_HEADERS) throw new HttpError(431);
            int c = l.indexOf(':');
            if (c <= 0) throw new HttpError(400);
            String name = l.substring(0, c);
            if (!name.matches("[A-Za-z0-9-]+")) throw new HttpError(400);
            String value = l.substring(c + 1).trim();
            if (!value.matches("[\\x20-\\x7E]*")) throw new HttpError(400);
            if (headers.put(name.toLowerCase(java.util.Locale.ROOT), value) != null) throw new HttpError(400);
        }
        if (headers.containsKey("transfer-encoding")) throw new HttpError(400);
        byte[] body = new byte[0];
        String cl = headers.get("content-length");
        if (method.equals("POST") && cl == null) throw new HttpError(400);
        if (cl != null) {
            if (!cl.matches("[0-9]{1,9}")) throw new HttpError(400);
            int n = Integer.parseInt(cl);
            if (n > MAX_BODY_BYTES) throw new HttpError(413);
            body = in.readNBytes(n);
            if (body.length != n) throw new HttpError(400);
        }
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        String query = q < 0 ? "" : target.substring(q + 1);
        return new Request(method, path, query, Map.copyOf(headers), body);
    }

    /** Reads up to the blank line ending the headers, never more than MAX_HEADER_BYTES. */
    private static byte[] readHead(InputStream in) throws IOException, HttpError {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int state = 0; // matched bytes of \r\n\r\n
        while (true) {
            int b = in.read();
            if (b < 0) throw new IOException("closed before the request ended");
            buf.write(b);
            if (buf.size() > MAX_HEADER_BYTES) throw new HttpError(431);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = b == '\r' ? 1 : 0;
            if (state == 4) {
                byte[] all = buf.toByteArray();
                return java.util.Arrays.copyOf(all, all.length - 4);
            }
        }
    }

    private static Response error(int status) {
        return Response.text(status, "text/plain; charset=utf-8", reason(status) + "\n");
    }

    private static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 204: return "No Content";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 409: return "Conflict";
            case 413: return "Payload Too Large";
            case 429: return "Too Many Requests";
            case 431: return "Request Header Fields Too Large";
            case 502: return "Bad Gateway";
            default: return status >= 500 ? "Internal Server Error" : "Error";
        }
    }

    private static void write(OutputStream out, Response r) throws IOException {
        StringBuilder sb = new StringBuilder("HTTP/1.1 ").append(r.status()).append(' ').append(reason(r.status())).append("\r\n");
        for (Map.Entry<String, String> h : r.headers().entrySet()) {
            sb.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
        }
        sb.append("Content-Length: ").append(r.body().length).append("\r\nConnection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(r.body());
        out.flush();
    }

    /** Lets the client finish sending (up to a little) so closing does not reset the connection under our answer. */
    private static void drain(InputStream in) {
        try {
            byte[] junk = new byte[2048];
            int total = 0;
            while (total < 65536) {
                int n = in.read(junk);
                if (n < 0) return;
                total += n;
            }
        } catch (SocketTimeoutException e) {
            // enough waiting
        } catch (IOException e) {
            // already gone
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // already closed
        }
    }
}
