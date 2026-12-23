// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A folder of encrypted records, each a name and a value. Plain Java, no Android, so the whole of
 * it is tested on a computer.
 *
 * - One file per record, so changing one record rewrites one small file.
 * - Each record is encrypted with AES-256-GCM, a fresh random nonce every time. GCM also detects
 *   any change to the file, so a damaged or tampered record is refused, never read wrongly.
 * - The file name is a keyed hash of the record name, so the folder does not leak the names.
 * - The file name and the store's level are bound into the check, so a record cannot be moved to
 *   another name or into the other store without being noticed.
 * - The record key and the name key are both derived from the data key, with a label each, so the
 *   data key itself is only ever used to derive.
 *
 * Not built for thousands of records: listing the names opens every record.
 */
final class RecordFiles implements Records {
    static final int MAX_VALUE_BYTES = 1 << 20;
    private static final int VERSION = 1;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String SUFFIX = ".rec";
    // One writer at a time in the whole app. Two objects over the same folder (the private store
    // makes a fresh one each time it is asked) would otherwise share a temporary file name.
    // Records are small and rare, so waiting here costs nothing.
    private static final Object WRITING = new Object();

    private final File folder;
    private final String level;
    private final SecretKeySpec recordKey;
    private final SecretKeySpec nameKey;
    private final SecureRandom random = new SecureRandom();

    /** What a listing found: the names that opened, and how many records did not. */
    static final class Listing {
        final List<String> names;
        final int unreadable;

        Listing(List<String> names, int unreadable) {
            this.names = names;
            this.unreadable = unreadable;
        }
    }

    /** {@code level} says which store this is ("working" or "private"), and goes into every check. */
    RecordFiles(File folder, String level, byte[] dataKey) throws StoreException {
        if (dataKey.length != KeyEnvelope.DATA_KEY_BYTES) {
            throw new StoreException("The data key has the wrong length");
        }
        this.folder = folder;
        this.level = level;
        this.recordKey = new SecretKeySpec(derive(dataKey, "ownbridge-record-key-v1"), "AES");
        this.nameKey = new SecretKeySpec(derive(dataKey, "ownbridge-name-key-v1"), "HmacSHA256");
    }

    @Override
    public void put(String name, byte[] value) throws StoreException {
        if (value.length > MAX_VALUE_BYTES) {
            throw new StoreException("A record may hold at most " + MAX_VALUE_BYTES + " bytes");
        }
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        byte[] plain = ByteBuffer.allocate(4 + nameBytes.length + value.length)
                .putInt(nameBytes.length).put(nameBytes).put(value).array();
        String fileName = fileNameFor(name);
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, recordKey, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(checkText(fileName));
            byte[] sealed = cipher.doFinal(plain);
            byte[] file = new byte[1 + NONCE_BYTES + sealed.length];
            file[0] = VERSION;
            System.arraycopy(nonce, 0, file, 1, NONCE_BYTES);
            System.arraycopy(sealed, 0, file, 1 + NONCE_BYTES, sealed.length);
            synchronized (WRITING) {
                KeyEnvelope.writeWhole(new File(folder, fileName), file);
            }
        } catch (GeneralSecurityException failed) {
            throw new StoreException("Cannot lock the record", failed);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /** The value, or null if there is no record of that name. A damaged record throws. */
    @Override
    public byte[] get(String name) throws StoreException {
        File file = new File(folder, fileNameFor(name));
        if (!file.isFile()) {
            return null;
        }
        Record record = open(file);
        if (!record.name.equals(name)) {
            throw new StoreException("A record holds a different name than its file says");
        }
        return record.value;
    }

    @Override
    public void remove(String name) throws StoreException {
        try {
            synchronized (WRITING) {
                Files.deleteIfExists(new File(folder, fileNameFor(name)).toPath());
            }
        } catch (IOException failed) {
            throw new StoreException("Cannot remove the record", failed);
        }
    }

    /** Every record's name, in order. A record that will not open is counted, not hidden. */
    @Override
    public Listing list() {
        List<String> names = new ArrayList<>();
        int unreadable = 0;
        File[] files = folder.listFiles((dir, file) -> file.endsWith(SUFFIX));
        if (files != null) {
            for (File file : files) {
                try {
                    names.add(open(file).name);
                } catch (StoreException damaged) {
                    unreadable++;
                }
            }
        }
        Collections.sort(names);
        return new Listing(names, unreadable);
    }

    /** Erases every record in this folder. */
    void eraseAll() throws StoreException {
        File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(SUFFIX) && !file.delete()) {
                throw new StoreException("Cannot erase " + file.getName());
            }
        }
    }

    // ---- Inside ---------------------------------------------------------------------------

    private static final class Record {
        final String name;
        final byte[] value;

        Record(String name, byte[] value) {
            this.name = name;
            this.value = value;
        }
    }

    private Record open(File file) throws StoreException {
        byte[] bytes = KeyEnvelope.readWhole(file);
        if (bytes.length <= 1 + NONCE_BYTES || bytes[0] != VERSION) {
            throw new StoreException("A record is damaged or from a newer OwnBridge");
        }
        byte[] plain = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, recordKey,
                    new GCMParameterSpec(TAG_BITS, bytes, 1, NONCE_BYTES));
            cipher.updateAAD(checkText(file.getName()));
            plain = cipher.doFinal(bytes, 1 + NONCE_BYTES, bytes.length - 1 - NONCE_BYTES);
            ByteBuffer in = ByteBuffer.wrap(plain);
            int nameLength = in.getInt();
            if (nameLength < 0 || nameLength > in.remaining()) {
                throw new StoreException("A record is damaged");
            }
            byte[] name = new byte[nameLength];
            in.get(name);
            byte[] value = new byte[in.remaining()];
            in.get(value);
            return new Record(new String(name, StandardCharsets.UTF_8), value);
        } catch (GeneralSecurityException failed) {
            throw new StoreException("A record failed its check, so it was changed or damaged", failed);
        } finally {
            if (plain != null) {
                Arrays.fill(plain, (byte) 0);
            }
        }
    }

    private String fileNameFor(String name) throws StoreException {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(nameKey);
            byte[] hash = mac.doFinal(name.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2 + SUFFIX.length());
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.append(SUFFIX).toString();
        } catch (GeneralSecurityException failed) {
            throw new StoreException("Cannot make a file name", failed);
        }
    }

    private byte[] checkText(String fileName) {
        return ("ownbridge-record-v1|" + level + "|" + fileName).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] derive(byte[] dataKey, String label) throws StoreException {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(dataKey, "HmacSHA256"));
            return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failed) {
            throw new StoreException("Cannot derive a key", failed);
        }
    }
}
