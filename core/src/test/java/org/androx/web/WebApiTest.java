// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.androx.identity.NodeIdentity;
import org.androx.join.ClusterNode;
import org.androx.join.InMemoryNetwork;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class WebApiTest {
    private static final long GB = 1024L * 1024 * 1024;
    private static final String HOST = "127.0.0.1:8080";
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final InMemoryNetwork net = new InMemoryNetwork();
    private final ClusterNode a = new ClusterNode("a.local", NodeIdentity.generate(), new SimulatedBackend(30, 4 * GB, 80), clock, net);
    private final ClusterNode b = new ClusterNode("b.local", NodeIdentity.generate(), new SimulatedBackend(55, 2 * GB, 60), clock, net);
    private final LoginCodes codes = new LoginCodes(clock);
    private final Sessions sessions = new Sessions(clock);
    private final StatsHistory history = new StatsHistory(30);
    private final StatsSampler sampler = new StatsSampler(a, history, clock);
    private final WebApi api;

    public WebApiTest() {
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        a.confirm(a.joinPending("b.local", b.issuePairingCode()));
        api = new WebApi(a, codes, sessions, history, java.util.Set.of(HOST));
        sampler.sampleOnce();
    }

    private static MiniHttp.Request get(String path, String query, String cookie) {
        Map<String, String> h = new HashMap<>();
        h.put("host", HOST);
        if (path.startsWith("/api/")) h.put("x-androx", "1");
        if (cookie != null) h.put("cookie", "androx_session=" + cookie);
        return new MiniHttp.Request("GET", path, query, h, new byte[0]);
    }

    private static MiniHttp.Request post(String path, String body, String cookie) {
        Map<String, String> h = new HashMap<>();
        h.put("host", HOST);
        h.put("origin", "http://" + HOST);
        h.put("x-androx", "1");
        if (cookie != null) h.put("cookie", "androx_session=" + cookie);
        return new MiniHttp.Request("POST", path, "", h, body.getBytes(StandardCharsets.UTF_8));
    }

    private String login() {
        MiniHttp.Response r = api.handle(post("/api/login", "code=" + codes.issue(), null));
        Check.equal(200, r.status());
        String set = r.headers().get("Set-Cookie");
        return set.substring("androx_session=".length(), set.indexOf(';'));
    }

    private static String text(MiniHttp.Response r) {
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    public void aWrongHostHeaderIsRefusedEverywhere() {
        Map<String, String> h = Map.of("host", "evil.example:8080");
        Check.equal(403, api.handle(new MiniHttp.Request("GET", "/", "", h, new byte[0])).status());
        Check.equal(403, api.handle(new MiniHttp.Request("GET", "/api/cluster", "", Map.of(), new byte[0])).status());
    }

    public void pagesAreServedWithStrictSecurityHeaders() {
        for (String path : new String[] {"/", "/app.js", "/style.css"}) {
            MiniHttp.Response r = api.handle(get(path, "", null));
            Check.equal(200, r.status());
            Check.isTrue(r.headers().get("Content-Security-Policy").contains("default-src 'none'"), "CSP on " + path);
            Check.equal("nosniff", r.headers().get("X-Content-Type-Options"));
            Check.equal("no-store", r.headers().get("Cache-Control"));
            Check.equal("no-referrer", r.headers().get("Referrer-Policy"));
            Check.equal("DENY", r.headers().get("X-Frame-Options"));
        }
        Check.equal(404, api.handle(get("/nope", "", null)).status());
    }

    public void postsNeedTheCustomHeaderAndAMatchingOrigin() {
        MiniHttp.Request ok = post("/api/login", "code=AAAAAAAAAA", null);
        Check.equal(401, api.handle(ok).status());
        Map<String, String> noHeader = new HashMap<>(ok.headers());
        noHeader.remove("x-androx");
        Check.equal(403, api.handle(new MiniHttp.Request("POST", "/api/login", "", noHeader, ok.body())).status());
        Map<String, String> otherOrigin = new HashMap<>(ok.headers());
        otherOrigin.put("origin", "http://evil.example");
        Check.equal(403, api.handle(new MiniHttp.Request("POST", "/api/login", "", otherOrigin, ok.body())).status());
        Map<String, String> noOrigin = new HashMap<>(ok.headers());
        noOrigin.remove("origin");
        Check.equal(403, api.handle(new MiniHttp.Request("POST", "/api/login", "", noOrigin, ok.body())).status());
    }

    public void theApiNeedsASession() {
        Check.equal(401, api.handle(get("/api/cluster", "", null)).status());
        Check.equal(401, api.handle(get("/api/cluster", "", "forged")).status());
        Check.equal(401, api.handle(post("/api/start", "node=x&name=a&image=b&mem_mb=1", null)).status());
    }

    public void loginSetsAHardenedCookieAndLogoutEndsTheSession() {
        MiniHttp.Response r = api.handle(post("/api/login", "code=" + codes.issue(), null));
        String set = r.headers().get("Set-Cookie");
        Check.isTrue(set.contains("HttpOnly") && set.contains("SameSite=Strict") && set.contains("Path=/"), set);
        String token = set.substring("androx_session=".length(), set.indexOf(';'));
        Check.equal(200, api.handle(get("/api/cluster", "", token)).status());
        Check.equal(200, api.handle(post("/api/logout", "", token)).status());
        Check.equal(401, api.handle(get("/api/cluster", "", token)).status());
    }

    public void clusterListsThisNodeAndItsPeersWithLatestStats() {
        String t = login();
        String json = text(api.handle(get("/api/cluster", "", t)));
        Check.isTrue(json.contains(a.nodeId()) && json.contains(b.nodeId()), json);
        Check.isTrue(json.contains("\"self\":true"), json);
        Check.isTrue(json.contains("\"cpu\":55") && json.contains("\"cpu\":30"), json);
    }

    public void aPeerWorkloadCanBeStartedListedAndStopped() {
        String t = login();
        MiniHttp.Response s = api.handle(post("/api/start", "node=" + b.nodeId() + "&name=web&image=alpine&mem_mb=64", t));
        Check.equal(200, s.status());
        String list = text(api.handle(get("/api/workloads", "node=" + b.nodeId(), t)));
        Check.isTrue(list.contains("\"name\":\"web\"") && list.contains("RUNNING"), list);
        String id = list.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        Check.equal(200, api.handle(post("/api/stop", "node=" + b.nodeId() + "&id=" + id, t)).status());
        Check.isTrue(text(api.handle(get("/api/workloads", "node=" + b.nodeId(), t))).contains("STOPPED"), "not stopped");
        Check.equal(1, b.localWorkloads().size());
    }

    public void badInputIsA400WithAJsonErrorAndNeverTouchesABackend() {
        String t = login();
        for (String body : new String[] {
                "node=" + b.nodeId() + "&name=a%7Cb&image=x&mem_mb=1",
                "node=" + b.nodeId() + "&name=a&image=x&mem_mb=0",
                "node=" + b.nodeId() + "&name=a&image=x&mem_mb=99999999",
                "node=" + b.nodeId() + "&name=a&image=x&mem_mb=abc",
                "node=" + b.nodeId() + "&name=a&image=x",
                "node=notanode&name=a&image=x&mem_mb=1",
                "node=" + b.nodeId() + "&name=a&name=b&image=x&mem_mb=1",
                "node=" + b.nodeId() + "&name=%ZZ&image=x&mem_mb=1"}) {
            MiniHttp.Response r = api.handle(post("/api/start", body, t));
            Check.equal(400, r.status());
            Check.isTrue(text(r).startsWith("{\"error\":"), text(r));
        }
        Check.equal(0, b.localWorkloads().size());
    }

    public void aBackendRefusalIsA409() {
        String t = login();
        MiniHttp.Response r = api.handle(post("/api/start", "node=" + b.nodeId() + "&name=big&image=x&mem_mb=60000", t));
        Check.equal(409, r.status());
    }

    public void historyReturnsTheSamplesForANode() {
        String t = login();
        sampler.sampleOnce();
        String json = text(api.handle(get("/api/history", "node=" + b.nodeId(), t)));
        Check.isTrue(json.contains("\"cpu\":55"), json);
        Check.equal(400, api.handle(get("/api/history", "node=bad%20id", t)).status());
    }

    public void anUnreachablePeerShowsAsOfflineNotAnError() {
        net.unregister("b.local");
        sampler.sampleOnce();
        String t = login();
        String json = text(api.handle(get("/api/cluster", "", t)));
        Check.isTrue(json.contains("\"online\":false"), json);
    }

    public void jsonQuotingEscapesDangerousCharacters() {
        Check.equal("\"a\\\"b\\\\c\\n\\u003cscript\\u003e\\u0001\"", Json.quote("a\"b\\c\n<script>\u0001"));
    }

    public void formParsingIsStrict() {
        Check.equal("a b", Form.parse("x=a+b").get("x"));
        Check.equal("é", Form.parse("x=%C3%A9").get("x"));
        Check.throwsIllegalArgument(() -> Form.parse("x=%C3"));
        Check.throwsIllegalArgument(() -> Form.parse("x=1&x=2"));
        Check.throwsIllegalArgument(() -> Form.parse("novalue"));
        Check.throwsIllegalArgument(() -> Form.parse("a=1&".repeat(40)));
    }

    public void apiReadsNeedTheCustomHeaderToo() {
        String t = login();
        Map<String, String> h = new HashMap<>();
        h.put("host", HOST);
        h.put("cookie", "androx_session=" + t);
        Check.equal(403, api.handle(new MiniHttp.Request("GET", "/api/cluster", "", h, new byte[0])).status());
    }
}
