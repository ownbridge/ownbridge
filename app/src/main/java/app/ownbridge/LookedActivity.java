// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;

/**
 * An activity that follows the owner's choice of dark or light, which may depend on the time of
 * day. Dark unless the owner chose otherwise. Every screen of OwnBridge starts from this, so they all look alike.
 */
abstract class LookedActivity extends Activity {
    /** Must happen before anything is drawn. */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        int theme = new LookStore(base).lookNow();
        if (theme == LookStore.FOLLOW_PHONE) {
            return;
        }
        Configuration change = new Configuration();
        change.fontScale = 0; // Leave the phone's text size alone.
        change.uiMode = theme == LookStore.DARK
                ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        applyOverrideConfiguration(change);
    }
}
