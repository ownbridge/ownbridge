// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.io.File;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Gets one big file whole: carries on where it stopped, tries again when the line drops, and checks the hash before
 * the file gets its real name. Plain Java. The line itself is in Door, so this can be tried without internet.
 */
final class Fetch {
    /** Adds to the end of the file. May stop halfway, with or without a fault. */
    interface Line {
        void addTo(File part) throws IOException;
    }

    interface Pause {
        void seconds(int seconds) throws InterruptedException;
    }

    /** The server said no. */
    static final class Refused extends IOException {
        /** False if asking again later can help. */
        final boolean forGood;

        Refused(String message, boolean forGood) {
            super(message);
            this.forGood = forGood;
        }

        static Refused by(int status) {
            boolean later = status == 408 || status == 429 || status >= 500;
            String why = switch (status) {
                case 401, 403 -> ". This file is not open to everybody: it may need an account";
                case 404 -> ". The file is not there";
                case 429 -> ". It was asked too much";
                default -> "";
            };
            return new Refused("The server answered " + status + why + ".", !later);
        }
    }

    enum End { READY, STOPPED, FAILED }

    /** @param why in plain words if it failed, or else empty */
    record Result(End end, String why) { }

    /** How long to wait after each try in a row that brought nothing. After the last one it gives up. */
    static final int[] WAIT_SECONDS = {5, 10, 20, 40, 60, 120, 120, 120};
    private static final long SPARE_BYTES = 1_000_000_000L;

    private Fetch() {
    }

    /**
     * @param stopped asked again and again. To stop at once, interrupt the thread too
     * @param events  what went wrong or right on the way, in plain words
     */
    static Result run(File part, File whole, long bytes, String sha256, Line line, Pause pause,
                      BooleanSupplier stopped, Consumer<String> events) {
        if (part.length() > bytes) {
            part.delete();
        }
        int inVain = 0;
        while (part.length() < bytes) {
            if (stopped.getAsBoolean()) {
                return new Result(End.STOPPED, "");
            }
            File folder = part.getParentFile();
            if (folder.getUsableSpace() < bytes - part.length() + SPARE_BYTES) {
                return new Result(End.FAILED, "There is not enough free storage. It needs " + gigabytes(bytes - part.length() + SPARE_BYTES)
                        + ", with 1 GB to spare, and " + gigabytes(folder.getUsableSpace()) + " is free.");
            }
            long before = part.length();
            try {
                line.addTo(part);
                if (part.length() < bytes) {
                    throw new IOException("The connection ended too early.");
                }
            } catch (IOException fault) {
                if (stopped.getAsBoolean()) {
                    return new Result(End.STOPPED, "");
                }
                if (part.length() == bytes) {
                    break; // It dropped after the last byte.
                }
                String why = words(fault);
                if (fault instanceof Refused no && no.forGood) {
                    return new Result(End.FAILED, why);
                }
                inVain = part.length() > before ? 0 : inVain + 1;
                if (inVain > WAIT_SECONDS.length) {
                    return new Result(End.FAILED, why + " It was tried " + inVain + " times in a row.");
                }
                int wait = WAIT_SECONDS[Math.max(0, inVain - 1)];
                events.accept(why + " Trying again in " + wait + " seconds.");
                try {
                    pause.seconds(wait);
                } catch (InterruptedException stop) {
                    return new Result(End.STOPPED, "");
                }
            }
        }
        return check(part, whole, bytes, sha256, stopped, events);
    }

    private static Result check(File part, File whole, long bytes, String sha256, BooleanSupplier stopped, Consumer<String> events) {
        events.accept("All of it is in. Checking.");
        try {
            if (part.length() != bytes || !ModelFiles.hash(part).equals(sha256)) {
                part.delete();
                return new Result(End.FAILED, "What came in is not the file that was expected, so it was thrown away.");
            }
        } catch (IOException fault) {
            return stopped.getAsBoolean() ? new Result(End.STOPPED, "")
                    : new Result(End.FAILED, "The file could not be read back: " + fault.getMessage());
        }
        if (stopped.getAsBoolean()) {
            return new Result(End.STOPPED, "");
        }
        return part.renameTo(whole) ? new Result(End.READY, "") : new Result(End.FAILED, "The file could not be put in its place.");
    }

    /** The kind of fault stays with it, so the makers can look it up. */
    static String words(IOException fault) {
        if (fault instanceof Refused) {
            return fault.getMessage();
        }
        String kind = fault.getClass().getSimpleName(); // By name, because only Door may use network classes.
        String said = fault.getMessage() == null ? "" : fault.getMessage().replaceAll("\\s+", " ");
        return switch (kind) {
            case "UnknownHostException" -> "The address could not be found. Is there internet?";
            case "SocketTimeoutException" -> "The server was silent for too long.";
            default -> "It stopped: " + said.substring(0, Math.min(said.length(), 200));
        } + " (" + kind + ")";
    }

    static String gigabytes(long bytes) {
        return Math.round(bytes / 1e8) / 10.0 + " GB";
    }
}
