// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.androx.join.ClusterNode;
import org.androx.join.JoinDeniedException;
import org.androx.join.Peer;
import org.androx.join.Fingerprint;
import org.androx.join.WorkloadList;
import org.androx.node.NodeStats;
import org.androx.node.Workload;

/**
 * The web UI's routes. Deny by default: the Host must be one we listen on (stops DNS rebinding),
 * every POST needs a same-origin Origin and an X-Androx header (stops cross-site requests), and the
 * API needs a session from a one-time login code.
 */
public final class WebApi implements MiniHttp.Handler {
    static final String COOKIE = "androx_session";
    private static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; "
            + "connect-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'";

    private final ClusterNode node;
    private final LoginCodes codes;
    private final Sessions sessions;
    private final StatsHistory history;
    private final Set<String> allowedHosts;

    public WebApi(ClusterNode node, LoginCodes codes, Sessions sessions, StatsHistory history, Set<String> allowedHosts) {
        this.node = node;
        this.codes = codes;
        this.sessions = sessions;
        this.history = history;
        this.allowedHosts = Set.copyOf(allowedHosts);
    }

    @Override
    public MiniHttp.Response handle(MiniHttp.Request r) {
        String host = r.headers().get("host");
        if (host == null || !allowedHosts.contains(host)) return plain(403, "Forbidden");
        if (r.method().equals("GET")) {
            switch (r.path()) {
                case "/": return page("text/html; charset=utf-8", WebAssets.INDEX_HTML);
                case "/app.js": return page("text/javascript; charset=utf-8", WebAssets.APP_JS);
                case "/style.css": return page("text/css; charset=utf-8", WebAssets.STYLE_CSS);
                default:
                    if (!r.path().startsWith("/api/")) return plain(404, "Not Found");
                    // API reads need the custom header too, so another web page on this host cannot fire them.
                    if (!"1".equals(r.headers().get("x-androx"))) return plain(403, "Forbidden");
            }
        } else {
            if (!"1".equals(r.headers().get("x-androx"))) return plain(403, "Forbidden");
            if (!("http://" + host).equals(r.headers().get("origin"))) return plain(403, "Forbidden");
        }
        try {
            if (r.method().equals("POST") && r.path().equals("/api/login")) return login(r);
            String token = cookie(r);
            if (!sessions.valid(token)) return json(401, "{\"error\":\"login required\"}");
            if (r.method().equals("GET")) {
                switch (r.path()) {
                    case "/api/cluster": return cluster();
                    case "/api/history": return historyOf(Form.parse(r.query()));
                    case "/api/workloads": return workloads(Form.parse(r.query()));
                    default: return plain(404, "Not Found");
                }
            }
            switch (r.path()) {
                case "/api/logout":
                    sessions.revoke(token);
                    return new MiniHttp.Response(200, headers("application/json; charset=utf-8",
                            "Set-Cookie", COOKIE + "=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict"),
                            "{}".getBytes(StandardCharsets.UTF_8));
                case "/api/start": return start(Form.parse(new String(r.body(), StandardCharsets.UTF_8)));
                case "/api/stop": return stop(Form.parse(new String(r.body(), StandardCharsets.UTF_8)));
                default: return plain(404, "Not Found");
            }
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (IllegalStateException e) {
            return error(409, e.getMessage());
        } catch (JoinDeniedException e) {
            return error(502, "the other node did not accept the request");
        }
    }

    private MiniHttp.Response login(MiniHttp.Request r) {
        Map<String, String> f;
        try {
            f = Form.parse(new String(r.body(), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return json(401, "{\"error\":\"login failed\"}");
        }
        if (!codes.consume(f.get("code"))) return json(401, "{\"error\":\"login failed\"}");
        String token = sessions.create();
        return new MiniHttp.Response(200, headers("application/json; charset=utf-8",
                "Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=3600"),
                "{}".getBytes(StandardCharsets.UTF_8));
    }

    private MiniHttp.Response cluster() {
        StringBuilder sb = new StringBuilder("{\"nodes\":[");
        sb.append(nodeJson(node.nodeId(), true, node.address()));
        for (Peer p : node.peers()) sb.append(',').append(nodeJson(p.nodeId(), false, p.address()));
        return json(200, sb.append("]}").toString());
    }

    private String nodeJson(String id, boolean self, String address) {
        StringBuilder sb = new StringBuilder("{\"id\":").append(Json.quote(id))
                .append(",\"fingerprint\":").append(Json.quote(Fingerprint.of(id)))
                .append(",\"address\":").append(Json.quote(address))
                .append(",\"self\":").append(self);
        StatsHistory.Sample s = history.latest(id).orElse(null);
        if (s == null) {
            sb.append(",\"online\":").append(self).append(",\"cpu\":null,\"memFree\":null,\"battery\":null");
        } else {
            sb.append(",\"online\":").append(s.online())
                    .append(",\"cpu\":").append(s.online() ? Integer.toString(s.cpuPercent()) : "null")
                    .append(",\"memFree\":").append(s.online() ? Long.toString(s.memFreeBytes()) : "null")
                    .append(",\"battery\":").append(s.online() ? Integer.toString(s.batteryPercent()) : "null");
        }
        return sb.append('}').toString();
    }

    private MiniHttp.Response historyOf(Map<String, String> q) {
        String id = nodeParam(q);
        StringBuilder sb = new StringBuilder("{\"samples\":[");
        boolean first = true;
        for (StatsHistory.Sample s : history.samples(id)) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"t\":").append(s.at().getEpochSecond()).append(",\"online\":").append(s.online())
                    .append(",\"cpu\":").append(s.cpuPercent()).append(",\"memFree\":").append(s.memFreeBytes())
                    .append(",\"battery\":").append(s.batteryPercent()).append('}');
        }
        return json(200, sb.append("]}").toString());
    }

    private MiniHttp.Response workloads(Map<String, String> q) {
        WorkloadList l = node.workloadsOf(nodeParam(q));
        StringBuilder sb = new StringBuilder("{\"total\":").append(l.total()).append(",\"workloads\":[");
        boolean first = true;
        for (Workload w : l.items()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(workloadJson(w));
        }
        return json(200, sb.append("]}").toString());
    }

    private static String workloadJson(Workload w) {
        return "{\"id\":" + Json.quote(w.id()) + ",\"name\":" + Json.quote(w.name()) + ",\"image\":" + Json.quote(w.image())
                + ",\"memMb\":" + (w.memBytes() / (1024 * 1024)) + ",\"state\":" + Json.quote(w.state().name()) + "}";
    }

    private MiniHttp.Response start(Map<String, String> f) {
        String id = nodeParam(f);
        String name = required(f, "name");
        String image = required(f, "image");
        long mb;
        try {
            mb = Long.parseLong(required(f, "mem_mb"));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("mem_mb must be a number");
        }
        if (mb < 1 || mb > 65_536) throw new IllegalArgumentException("mem_mb must be between 1 and 65536");
        Workload w = node.startOn(id, name, image, mb * 1024 * 1024);
        return json(200, workloadJson(w));
    }

    private MiniHttp.Response stop(Map<String, String> f) {
        node.stopOn(nodeParam(f), required(f, "id"));
        return json(200, "{}");
    }

    /** A node id is 64 lowercase hex characters; whether it is this node or a trusted peer is checked by the node. */
    private static String nodeParam(Map<String, String> f) {
        String id = required(f, "node");
        if (!id.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("bad node id");
        return id;
    }

    private static String required(Map<String, String> f, String key) {
        String v = f.get(key);
        if (v == null || v.isEmpty() || v.length() > 200) throw new IllegalArgumentException("missing or bad " + key);
        return v;
    }

    private static String cookie(MiniHttp.Request r) {
        String c = r.headers().get("cookie");
        if (c == null || c.length() > 1024) return null;
        for (String part : c.split(";")) {
            String p = part.trim();
            if (p.startsWith(COOKIE + "=")) return p.substring(COOKIE.length() + 1);
        }
        return null;
    }

    private static MiniHttp.Response page(String type, String body) {
        return new MiniHttp.Response(200, headers(type), body.getBytes(StandardCharsets.UTF_8));
    }

    private static MiniHttp.Response json(int status, String body) {
        return new MiniHttp.Response(status, headers("application/json; charset=utf-8"), body.getBytes(StandardCharsets.UTF_8));
    }

    private static MiniHttp.Response error(int status, String message) {
        String m = message == null ? "refused" : message;
        return json(status, "{\"error\":" + Json.quote(m.length() > 200 ? m.substring(0, 200) : m) + "}");
    }

    private static MiniHttp.Response plain(int status, String text) {
        return new MiniHttp.Response(status, headers("text/plain; charset=utf-8"), (text + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, String> headers(String contentType, String... extra) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Content-Type", contentType);
        h.put("Content-Security-Policy", CSP);
        h.put("X-Content-Type-Options", "nosniff");
        h.put("Cache-Control", "no-store");
        h.put("Referrer-Policy", "no-referrer");
        h.put("X-Frame-Options", "DENY");
        for (int i = 0; i + 1 < extra.length; i += 2) h.put(extra[i], extra[i + 1]);
        return h;
    }
}
