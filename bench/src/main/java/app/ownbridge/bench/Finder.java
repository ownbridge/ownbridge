// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a link to Hugging Face into a line for the list of models. The size and the hash come from Hugging Face
 * itself, so the hash proves that a file came in whole. It says nothing about who made it.
 */
final class Finder {
    private static final Pattern LINK = Pattern.compile(
            "https://huggingface\\.co/([A-Za-z0-9._-]+/[A-Za-z0-9._-]+)(?:/(?:blob|resolve|tree)/([A-Za-z0-9._-]+)(?:/([A-Za-z0-9._/-]+))?)?/?(?:[?#].*)?");
    /** Nothing in a name may look like the end of a piece, or of a line, in the list of models. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._/-]{1,200}");
    private static final String ENDING = ".litertlm";

    /** @param file empty if the link is to all files of a model */
    record Link(String repo, String version, String file) { }

    private Finder() {
    }

    /** Fails with a reason for the owner. */
    static Link read(String text) {
        Matcher link = LINK.matcher(text.strip());
        if (!link.matches() || text.contains("..")) {
            throw new IllegalArgumentException("That is not a link to a model on huggingface.co.");
        }
        String file = link.group(3) == null ? "" : link.group(3);
        if (!file.isEmpty() && !file.endsWith(ENDING)) {
            throw new IllegalArgumentException("The bench can only run files that end in " + ENDING + ".");
        }
        return new Link(link.group(1), link.group(2) == null ? "main" : link.group(2), file);
    }

    /** Asks Hugging Face. The place of each model has the exact version in it, so the file cannot change later. */
    static List<Models.Model> look(Link link) throws IOException {
        try {
            return models(link, Door.aboutModel(link.repo(), link.version()));
        } catch (JSONException odd) {
            throw new IOException("Hugging Face gave an answer that the bench cannot read.", odd);
        }
    }

    static List<Models.Model> models(Link link, String answer) throws JSONException, IOException {
        JSONObject about = new JSONObject(answer);
        String commit = about.getString("sha");
        JSONArray files = about.getJSONArray("siblings");
        List<Models.Model> found = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject file = files.getJSONObject(i);
            String name = file.getString("rfilename");
            JSONObject large = file.optJSONObject("lfs");
            if (large == null || !NAME.matcher(name).matches() || !name.endsWith(ENDING) || !link.file().isEmpty() && !link.file().equals(name)) {
                continue;
            }
            long bytes = large.getLong("size");
            String sha256 = large.getString("sha256");
            if (!sha256.matches("[0-9a-f]{64}") || !commit.matches("[0-9a-f]{40}")) {
                continue;
            }
            String title = name.substring(name.lastIndexOf('/') + 1, name.length() - ENDING.length());
            String line = String.join(" | ", "own-" + sha256.substring(0, 8),
                    title + " (" + Fetch.gigabytes(bytes) + ")", "open", link.repo() + "/resolve/" + commit + "/" + name,
                    String.valueOf(bytes), sha256);
            try {
                found.addAll(Models.read(line)); // The same check as for the list that comes with the bench.
            } catch (IllegalArgumentException odd) {
                continue; // One odd file must not hide the others.
            }
        }
        if (found.isEmpty()) {
            throw new IOException("There is no " + ENDING + " file there that the bench can use.");
        }
        return found;
    }

    /** As the line in the list of the owner's own models. */
    static String line(Models.Model model) {
        return String.format(Locale.ROOT, "%s | %s | open | %s | %d | %s", model.id(), model.title(), model.name(),
                model.bytes(), model.sha256());
    }
}
