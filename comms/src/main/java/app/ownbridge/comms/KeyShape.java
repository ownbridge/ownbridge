// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

import java.util.regex.Pattern;

/** Whether typed text can be a key of Anthropic at all. It catches slips, not a wrong or old key. */
final class KeyShape {
    private static final Pattern KEY = Pattern.compile("sk-ant-[A-Za-z0-9_-]{20,300}");

    private KeyShape() {
    }

    static boolean fits(String key) {
        return KEY.matcher(key).matches();
    }
}
