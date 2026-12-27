// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;
import android.util.AtomicFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The lists, prompts and models that come with the bench, newer prompts from GitHub, and the results. */
final class Material {
    private final Context context;

    Material(Context context) {
        this.context = context.getApplicationContext();
    }

    Lists list(Job job) {
        return Lists.read(asset("lists/" + job.file + ".txt"));
    }

    List<Models.Model> models() {
        return Models.read(asset("models.txt"));
    }

    // ---- Prompts ---------------------------------------------------------------------------

    /** The newest: those that were fetched, or else those that came with the bench. */
    Prompts prompts() {
        Prompts own = Prompts.read(asset("prompts.txt"));
        try {
            if (fetched().getBaseFile().exists()) {
                Prompts newer = Prompts.read(new String(fetched().readFully(), StandardCharsets.UTF_8));
                return Integer.parseInt(newer.version) >= Integer.parseInt(own.version) ? newer : own;
            }
        } catch (IOException | RuntimeException damaged) {
            // Then its own ones are used. The version on the screen shows it.
        }
        return own;
    }

    /** Fetches the prompts, and keeps them only if they can be read. */
    Prompts fetchPrompts() throws IOException {
        String text = Door.prompts();
        Prompts prompts = Prompts.read(text);
        keep(fetched(), text);
        return prompts;
    }

    private AtomicFile fetched() {
        return new AtomicFile(new File(context.getFilesDir(), "prompts.txt"));
    }

    // ---- Results ---------------------------------------------------------------------------

    /** @param toShare true for the block to copy, false for what only the owner reads */
    String results(boolean toShare) {
        AtomicFile file = resultFile(toShare);
        try {
            return file.getBaseFile().exists() ? new String(file.readFully(), StandardCharsets.UTF_8) : "";
        } catch (IOException damaged) {
            return "The saved results could not be read.";
        }
    }

    synchronized void addResult(boolean toShare, String text) throws IOException {
        String before = results(toShare);
        keep(resultFile(toShare), before.isEmpty() ? text : before + "\n\n" + text);
    }

    void eraseResults() {
        resultFile(true).delete();
        resultFile(false).delete();
    }

    private AtomicFile resultFile(boolean toShare) {
        return new AtomicFile(new File(context.getFilesDir(), toShare ? "results.txt" : "results-owner.txt"));
    }

    private static void keep(AtomicFile file, String text) throws IOException {
        FileOutputStream out = file.startWrite();
        try {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException failed) {
            file.failWrite(out);
            throw failed;
        }
    }

    private String asset(String name) {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] piece = new byte[8192];
            for (int read = in.read(piece); read >= 0; read = in.read(piece)) {
                all.write(piece, 0, read);
            }
            return new String(all.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException missing) {
            throw new UncheckedIOException(missing);
        }
    }
}
