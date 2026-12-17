// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.androx.identity.NodeIdentity;
import org.androx.node.SimulatedBackend;
import org.androx.testing.Check;
import org.androx.testing.MutableClock;

public class ConcurrentAskTest {
    private static final long GB = 1024L * 1024 * 1024;

    /** Delivers each request after a random short delay, so requests sent in order can arrive out of order. */
    private static final class JitterNetwork implements Network {
        private final InMemoryNetwork inner = new InMemoryNetwork();
        private final Random rnd = new Random(7);

        @Override
        public String register(String address, Endpoint endpoint) {
            return inner.register(address, endpoint);
        }

        @Override
        public Endpoint connect(String address) {
            Endpoint e = inner.connect(address);
            return req -> {
                try {
                    Thread.sleep(rnd.nextInt(15));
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

    public void manyRequestsToTheSamePeerAtOnceAllSucceed() throws InterruptedException {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        JitterNetwork net = new JitterNetwork();
        ClusterNode a = new ClusterNode("a.local", NodeIdentity.generate(), new SimulatedBackend(30, 4 * GB, 80), clock, net);
        ClusterNode b = new ClusterNode("b.local", NodeIdentity.generate(), new SimulatedBackend(40, 4 * GB, 80), clock, net);
        b.confirm(b.joinPending("a.local", a.issuePairingCode()));
        AtomicInteger failures = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < 12; t++) {
            Thread th = new Thread(() -> {
                for (int i = 0; i < 6; i++) {
                    try {
                        b.statusOf(a.nodeId());
                    } catch (RuntimeException e) {
                        failures.incrementAndGet();
                    }
                }
            });
            threads.add(th);
            th.start();
        }
        for (Thread th : threads) th.join();
        Check.equal(0, failures.get());
    }
}
