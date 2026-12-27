// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.link;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;

/**
 * Whether another app is signed with the same key as this one. Both apps ask this about each other with
 * every message. Without it, any app could take the name of Comms and be given the slips.
 *
 * <p>It compares with our own signature and not with a fingerprint in the code, so test builds, which have a
 * throwaway key, are checked in the same way.
 */
public final class SameOwner {
    private SameOwner() {
    }

    /** The app under this name. */
    public static boolean signed(Context context, String app) {
        return context.getPackageManager().checkSignatures(context.getPackageName(), app)
                == PackageManager.SIGNATURE_MATCH;
    }

    /** The sender of a message, as Android itself gives it, must be this app and be signed with our key. */
    public static boolean sent(Context context, int sender, String app) {
        try {
            return context.getPackageManager().getPackageUid(app, 0) == sender
                    && context.getPackageManager().checkSignatures(Process.myUid(), sender)
                    == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException gone) {
            return false;
        }
    }
}
