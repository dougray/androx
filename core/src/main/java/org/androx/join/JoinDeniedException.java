// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.join;

/** Joining failed. The message never says which check failed. */
public class JoinDeniedException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public JoinDeniedException(String message) {
        super(message);
    }
}
