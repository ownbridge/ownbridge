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
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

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
        List<Models.Model> models = new ArrayList<>(Models.read(asset("models.txt")));
        for (Models.Model own : ownModels()) {
            if (models.stream().noneMatch(each -> each.sha256().equals(own.sha256()))) {
                models.add(own);
            }
        }
        return models;
    }

    // ---- Models that the owner added -------------------------------------------------------

    private List<Models.Model> ownModels() {
        try {
            return ownFile().getBaseFile().exists()
                    ? Models.read(new String(ownFile().readFully(), StandardCharsets.UTF_8)) : List.of();
        } catch (IOException | RuntimeException damaged) {
            return List.of(); // They can be looked up again. The files on the phone stay, and are found by their hash.
        }
    }

    /** Returns false if it is there already. */
    boolean addOwnModel(Models.Model model) throws IOException {
        if (models().stream().anyMatch(each -> each.sha256().equals(model.sha256()))) {
            return false;
        }
        List<Models.Model> own = new ArrayList<>(ownModels());
        own.add(model);
        keepOwn(own);
        return true;
    }

    void removeOwnModel(Models.Model model) throws IOException {
        List<Models.Model> own = new ArrayList<>(ownModels());
        own.removeIf(each -> each.sha256().equals(model.sha256()));
        keepOwn(own);
    }

    private void keepOwn(List<Models.Model> own) throws IOException {
        keep(ownFile(), own.stream().map(Finder::line).collect(Collectors.joining("\n")));
    }

    private AtomicFile ownFile() {
        return new AtomicFile(new File(context.getFilesDir(), "own-models.txt"));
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
