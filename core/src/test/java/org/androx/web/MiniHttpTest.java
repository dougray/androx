// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.androx.testing.Check;

public class MiniHttpTest {
    private static MiniHttp server(MiniHttp.Handler h) {
        return new MiniHttp("127.0.0.1", 0, h, 8, 1000);
    }

    private static final MiniHttp.Handler ECHO = r -> MiniHttp.Response.text(200, "text/plain",
            r.method() + " " + r.path() + "?" + r.query() + " " + new String(r.body(), StandardCharsets.UTF_8));

    private static String exchange(MiniHttp s, String raw) throws IOException {
        try (Socket c = new Socket("127.0.0.1", s.port())) {
            c.setSoTimeout(5000);
            OutputStream out = c.getOutputStream();
            out.write(raw.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            InputStream in = c.getInputStream();
            byte[] b = new byte[1024];
            int n;
            try {
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            } catch (IOException e) {
                // reset by server after its answer
            }
            return buf.toString(StandardCharsets.ISO_8859_1);
        }
    }

    public void answersAGetAndAPost() throws IOException {
        try (MiniHttp s = server(ECHO)) {
            String g = exchange(s, "GET /a/b?x=1 HTTP/1.1\r\nHost: h\r\n\r\n");
            Check.isTrue(g.startsWith("HTTP/1.1 200 OK\r\n"), g);
            Check.isTrue(g.endsWith("GET /a/b?x=1 "), g);
            String p = exchange(s, "POST /p HTTP/1.1\r\nHost: h\r\nContent-Length: 5\r\n\r\nhello");
            Check.isTrue(p.endsWith("POST /p? hello"), p);
        }
    }

    public void everyResponseCarriesLengthAndClosesTheConnection() throws IOException {
        try (MiniHttp s = server(ECHO)) {
            String g = exchange(s, "GET / HTTP/1.1\r\nHost: h\r\n\r\n");
            Check.isTrue(g.contains("Content-Length: "), g);
            Check.isTrue(g.contains("Connection: close"), g);
        }
    }

    public void otherMethodsAreRefused() throws IOException {
        try (MiniHttp s = server(ECHO)) {
            Check.isTrue(exchange(s, "DELETE /x HTTP/1.1\r\nHost: h\r\n\r\n").startsWith("HTTP/1.1 405"), "DELETE");
            Check.isTrue(exchange(s, "PUT /x HTTP/1.1\r\nHost: h\r\n\r\n").startsWith("HTTP/1.1 405"), "PUT");
        }
    }

    public void malformedRequestsGet400() throws IOException {
        try (MiniHttp s = server(ECHO)) {
            for (String bad : new String[] {
                    "GARBAGE\r\n\r\n",
                    "GET x HTTP/1.1\r\nHost: h\r\n\r\n",
                    "GET / HTTP/2.0\r\nHost: h\r\n\r\n",
                    "GET / HTTP/1.1\r\nHost: h\r\nBad Header\r\n\r\n",
                    "GET / HTTP/1.1\r\n folded: x\r\nHost: h\r\n\r\n",
                    "GET /a b HTTP/1.1\r\nHost: h\r\n\r\n",
                    "POST / HTTP/1.1\r\nHost: h\r\n\r\n",
                    "POST / HTTP/1.1\r\nHost: h\r\nContent-Length: abc\r\n\r\n",
                    "POST / HTTP/1.1\r\nHost: h\r\nContent-Length: 1\r\nContent-Length: 1\r\n\r\nx",
                    "POST / HTTP/1.1\r\nHost: h\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n"}) {
                String r = exchange(s, bad);
                Check.isTrue(r.startsWith("HTTP/1.1 400"), "expected 400 for " + bad.replace("\r\n", "|") + " got " + r);
            }
        }
    }

    public void oversizedHeadersAndBodiesAreRefused() throws IOException {
        try (MiniHttp s = server(ECHO)) {
            String big = "GET / HTTP/1.1\r\nHost: h\r\nX: " + "a".repeat(9000) + "\r\n\r\n";
            Check.isTrue(exchange(s, big).startsWith("HTTP/1.1 431"), "headers");
            String body = "POST / HTTP/1.1\r\nHost: h\r\nContent-Length: 5000\r\n\r\n" + "a".repeat(5000);
            Check.isTrue(exchange(s, body).startsWith("HTTP/1.1 413"), "body");
        }
    }

    public void aSlowClientIsCutOff() throws IOException {
        try (MiniHttp s = server(ECHO); Socket c = new Socket("127.0.0.1", s.port())) {
            c.setSoTimeout(6000);
            c.getOutputStream().write("GET / HTTP/1.1\r\nHo".getBytes(StandardCharsets.ISO_8859_1));
            long start = System.currentTimeMillis();
            int r;
            try {
                r = c.getInputStream().read();
            } catch (IOException e) {
                r = -1;
            }
            Check.equal(-1, r);
            Check.isTrue(System.currentTimeMillis() - start < 5000, "slow client held the connection too long");
        }
    }

    public void connectionsOverTheCapAreClosed() throws IOException {
        try (MiniHttp s = new MiniHttp("127.0.0.1", 0, ECHO, 2, 3000)) {
            try (Socket a = new Socket("127.0.0.1", s.port()); Socket b = new Socket("127.0.0.1", s.port())) {
                a.getOutputStream().write("GET".getBytes());
                b.getOutputStream().write("GET".getBytes());
                try { Thread.sleep(200); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                try (Socket c = new Socket("127.0.0.1", s.port())) {
                    c.setSoTimeout(2000);
                    c.getOutputStream().write("GET / HTTP/1.1\r\nHost: h\r\n\r\n".getBytes());
                    int r;
                    try {
                        r = c.getInputStream().read();
                    } catch (IOException e) {
                        r = -1;
                    }
                    Check.equal(-1, r);
                }
            }
        }
    }

    public void aThrowingHandlerGivesAGeneric500() throws IOException {
        try (MiniHttp s = server(r -> { throw new IllegalStateException("secret detail"); })) {
            String r = exchange(s, "GET / HTTP/1.1\r\nHost: h\r\n\r\n");
            Check.isTrue(r.startsWith("HTTP/1.1 500"), r);
            Check.isTrue(!r.contains("secret detail"), "leaked exception text");
        }
    }

    public void headersAreLowercasedAndHandlerHeadersAreSent() throws IOException {
        try (MiniHttp s = server(r -> new MiniHttp.Response(200, Map.of("X-Test", r.headers().get("host")), new byte[0]))) {
            String r = exchange(s, "GET / HTTP/1.1\r\nHOST: example:1\r\n\r\n");
            Check.isTrue(r.contains("X-Test: example:1\r\n"), r);
        }
    }

    public void responseHeadersCannotInjectNewlines() {
        Check.throwsIllegalArgument(() -> new MiniHttp.Response(200, Map.of("X-A", "b\r\nSet-Cookie: x"), new byte[0]));
    }

    public void closingTheServerCutsInFlightConnectionsAtOnce() throws Exception {
        MiniHttp s = new MiniHttp("127.0.0.1", 0, ECHO, 4, 20_000);
        try (java.net.Socket c = new java.net.Socket("127.0.0.1", s.port())) {
            c.getOutputStream().write("GET / HTTP/1.1\r\nHost: x".getBytes(java.nio.charset.StandardCharsets.US_ASCII)); // never finished
            c.getOutputStream().flush();
            Thread.sleep(200);
            s.close();
            c.setSoTimeout(2000); // the server's own limits are 20 s and 60 s; closing must not wait for them
            int r;
            try {
                r = c.getInputStream().read();
            } catch (java.net.SocketTimeoutException e) {
                throw new AssertionError("an in-flight connection survived close()");
            } catch (java.io.IOException reset) {
                r = -1;
            }
            Check.equal(-1, r);
        } finally {
            s.close();
        }
    }
}
