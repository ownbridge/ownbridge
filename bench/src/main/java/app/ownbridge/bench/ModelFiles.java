// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Where the files of the open models are. Each is named after its hash, so a new version of a model never meets the
 * file of the old one. A file that is not whole yet, or not checked, has another ending and is never loaded.
 */
final class ModelFiles {
    private final File folder;

    ModelFiles(Context context) {
        folder = new File(context.getNoBackupFilesDir(), "models");
        folder.mkdirs();
    }

    File file(Models.Model model) {
        return new File(folder, model.sha256() + ".litertlm");
    }

    File part(Models.Model model) {
        return new File(folder, model.sha256() + ".part");
    }

    boolean isReady(Models.Model model) {
        return file(model).length() == model.bytes();
    }

    /** How many bytes are in, also while it is being fetched. */
    long have(Models.Model model) {
        return isReady(model) ? model.bytes() : part(model).length();
    }

    void delete(Models.Model model) {
        part(model).delete(); // First, or it could still get its real name in between.
        file(model).delete();
    }

    /** Also what is left of models that are no longer in the list. Returns how many bytes that freed. */
    long deleteAll() {
        long freed = 0;
        File[] files = folder.listFiles();
        for (File each : files == null ? new File[0] : files) {
            long size = each.length();
            freed += each.delete() ? size : 0;
        }
        return freed;
    }

    /** The SHA-256 of a file. Stops with a fault if the thread is interrupted. */
    static String hash(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        byte[] piece = new byte[1 << 20];
        try (InputStream in = new DigestInputStream(new FileInputStream(file), digest)) {
            while (in.read(piece) >= 0) {
                if (Thread.interrupted()) {
                    throw new IOException("Stopped.");
                }
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte each : digest.digest()) {
            hex.append(String.format(Locale.ROOT, "%02x", each));
        }
        return hex.toString();
    }
}
