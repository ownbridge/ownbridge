// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.List;

/**
 * The AIs to try, one on each line of a file: what it is called here, its name on the screen, its kind, and then
 * what that kind needs. So a new version of Claude, or another model that the same engine runs, is one new line.
 *
 * <pre>
 * nano    | on screen | nano   | fast, full or full-preview
 * gemma   | on screen | open   | place on Hugging Face | bytes | SHA-256
 * claude  | on screen | claude | exact model | dollars per million tokens in | and out | off if thinking can be off
 * </pre>
 */
final class Models {
    enum Kind { NANO, OPEN, CLAUDE }

    record Model(String id, String title, Kind kind, String name, long bytes, String sha256,
                 double priceIn, double priceOut, boolean thinkingCanBeOff) {
        boolean isOnPhone() {
            return kind != Kind.CLAUDE;
        }
    }

    private Models() {
    }

    static List<Model> read(String file) {
        List<Model> models = new ArrayList<>();
        for (String line : file.split("\n")) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\\|");
            if (f.length < 4) {
                throw new IllegalArgumentException("Cannot read this line of the models: " + line);
            }
            for (int i = 0; i < f.length; i++) {
                f[i] = f[i].strip();
            }
            models.add(switch (f[2]) {
                case "nano" -> new Model(f[0], f[1], Kind.NANO, f[3], 0, "", 0, 0, true);
                case "open" -> open(f);
                case "claude" -> claude(f);
                default -> throw new IllegalArgumentException("Unknown kind of AI: " + f[2]);
            });
        }
        return models;
    }

    private static Model claude(String[] f) {
        if (f.length != 7) {
            throw new IllegalArgumentException("Cannot read the model " + f[0]);
        }
        return new Model(f[0], f[1], Kind.CLAUDE, f[3], 0, "", Double.parseDouble(f[4]), Double.parseDouble(f[5]), f[6].equals("off"));
    }

    private static Model open(String[] f) {
        if (f.length != 6 || !f[4].matches("[1-9][0-9]{0,11}") || !f[5].matches("[0-9a-f]{64}") || !f[3].matches("[A-Za-z0-9._\\-/]+") || f[3].contains("..")) {
            throw new IllegalArgumentException("Cannot read the model " + f[0]);
        }
        return new Model(f[0], f[1], Kind.OPEN, f[3], Long.parseLong(f[4]), f[5], 0, 0, true);
    }
}
