// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import java.time.Clock;
import java.time.Instant;
import org.androx.identity.NodeIdentity;
import org.androx.join.ClusterNode;
import org.androx.join.Endpoint;
import org.androx.join.InMemoryNetwork;
import org.androx.join.Network;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class StatsSamplerTest {
    private static final long GB = 1024L * 1024 * 1024;

    /** Every request takes a while, like a slow or unreachable peer. */
    private static final class SlowNetwork implements Network {
        private final InMemoryNetwork inner = new InMemoryNetwork();
        private final long delayMillis;

        SlowNetwork(long delayMillis) {
            this.delayMillis = delayMillis;
        }

        @Override
        public String register(String address, Endpoint endpoint) {
            return inner.register(address, endpoint);
        }

        @Override
        public Endpoint connect(String address) {
            Endpoint e = inner.connect(address);
            return req -> {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException x) {
                    throw new IllegalStateException(x);
                }
                return e.request(req);
            };
        }

        @Override
        public void close() {
            inner.close();
        }
    }

    public void slowPeersAreSampledAtTheSameTimeNotOneAfterAnother() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-18T00:00:00Z"));
        SlowNetwork net = new SlowNetwork(400);
        ClusterNode hub = new ClusterNode("hub.local", NodeIdentity.generate(), new SimulatedBackend(10, 4 * GB, 80), clock, net);
        for (int i = 0; i < 4; i++) {
            ClusterNode peer = new ClusterNode("p" + i + ".local", NodeIdentity.generate(), new SimulatedBackend(20 + i, 4 * GB, 80), clock, net);
            hub.confirm(hub.joinPending(peer.address(), peer.issuePairingCode()));
        }
        StatsHistory history = new StatsHistory(10);
        StatsSampler sampler = new StatsSampler(hub, history, Clock.systemUTC());
        long t0 = System.nanoTime();
        sampler.sampleOnce();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        Check.isTrue(ms < 1200, "4 slow peers took " + ms + " ms; they should be sampled in parallel");
        for (var p : hub.peers()) Check.isTrue(history.latest(p.nodeId()).orElseThrow().online(), "peer sample missing");
    }
}
