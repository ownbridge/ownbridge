// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.accounts.Account;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.widget.TextView;

import com.google.android.gms.auth.api.identity.AuthorizationClient;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.auth.api.identity.RevokeAccessRequest;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;

import java.io.IOException;
import java.util.List;

/**
 * A trial: does Google's own sign-in button give access to Gmail in a few taps, and does it last? This is the only page
 * of the bench that touches something real, the owner's mailbox, and only one mail in it ({@link TestMail}).
 *
 * <p>Google's library hands out a pass that works for about an hour. Every tap asks for one anew, and after the first
 * time Google gives it without a question. The bench never keeps it.
 */
public final class GmailActivity extends Page {
    private static final Scope READ_AND_ARCHIVE = new Scope("https://www.googleapis.com/auth/gmail.modify");
    private static final int GOOGLES_PAGE = 1;
    private static final String STILL_IN = "NOT signed out. Take the access away yourself, at "
            + "myaccount.google.com/connections.";

    /** What to do with a pass once there is one. */
    private interface Work {
        String run(String token) throws IOException, TestMail.Trouble;
    }

    private AuthorizationClient google;
    private TextView said;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        google = Identity.getAuthorizationClient(getApplicationContext()); // It can outlive this page.
        words("Gmail sign-in, a trial", 20);
        words("This signs in to your real mailbox. The bench looks only for a mail in your inbox with exactly the subject \""
                + TestMail.SUBJECT + "\", and can archive that one. It keeps nothing. Sign out when the trial is done.", 14);
        button("Sign in with Google", this::signIn);
        button("Read the test mail", () -> withPass("Reading…", token -> "Read. It starts with: "
                + TestMail.find(Door.GMAIL, token).start()));
        button("Archive the test mail", () -> withPass("Archiving…", token -> {
            TestMail.archive(Door.GMAIL, token);
            return "Archived. It is out of the inbox, and still in All Mail.";
        }));
        button("Sign out", this::signOut);
        said = words("Nothing done yet.", 16);
    }

    private static AuthorizationRequest request() {
        return AuthorizationRequest.builder().setRequestedScopes(List.of(READ_AND_ARCHIVE)).build();
    }

    private void signIn() {
        say("Asking Google…");
        google.authorize(request()).addOnSuccessListener(answer -> {
            if (!answer.hasResolution()) {
                say(isEnough(answer) ? "You are signed in already." : "Google did not give access to Gmail.");
                return;
            }
            try {
                startIntentSenderForResult(answer.getPendingIntent().getIntentSender(), GOOGLES_PAGE, null, 0, 0, 0);
            } catch (IntentSender.SendIntentException | RuntimeException gone) {
                say("Google's page did not open.");
            }
        }).addOnFailureListener(this::tellWhy);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != GOOGLES_PAGE) {
            return;
        }
        if (data == null) {
            say("You left Google's page, so you are not signed in.");
            return;
        }
        try {
            say(isEnough(google.getAuthorizationResultFromIntent(data)) ? "Signed in."
                    : "Google's page closed without giving access to Gmail.");
        } catch (ApiException no) {
            tellWhy(no);
        }
    }

    private static boolean isEnough(AuthorizationResult answer) {
        return answer.getAccessToken() != null && answer.getGrantedScopes().contains(READ_AND_ARCHIVE.getScopeUri());
    }

    /** Gets a pass without asking the owner anything, which is what the trial is about, and does this with it. */
    private void withPass(String meanwhile, Work work) {
        say(meanwhile);
        withPass(work, true);
    }

    private void withPass(Work work, boolean mayTryAgain) {
        google.authorize(request()).addOnSuccessListener(answer -> {
            if (answer.hasResolution() || !isEnough(answer)) {
                say("You are not signed in. Tap \"Sign in with Google\" first.");
                return;
            }
            String token = answer.getAccessToken();
            WORK.execute(() -> {
                String words;
                try {
                    words = work.run(token);
                } catch (TestMail.OldPass old) {
                    if (mayTryAgain) { // The phone may still have had a pass that Google took back. Then get a new one.
                        google.clearToken(ClearTokenRequest.builder().setToken(token).build())
                                .addOnSuccessListener(done -> withPass(work, false)).addOnFailureListener(this::tellWhy);
                        return;
                    }
                    words = old.getMessage();
                } catch (TestMail.Trouble trouble) {
                    words = trouble.getMessage();
                } catch (IOException noNetwork) { // While looking. Once it is changing something it is a Trouble.
                    words = "Could not reach Gmail. Nothing was changed.";
                } catch (RuntimeException fault) {
                    words = "A fault in the bench: " + fault.getClass().getSimpleName() + ". Look in Gmail.";
                }
                String all = words;
                onScreen(() -> say(all));
            });
        }).addOnFailureListener(this::tellWhy);
    }

    /**
     * Google wants to know for which account, and only Gmail can tell us. The address is not kept. It goes on when the
     * owner leaves the page, because a sign-out must not be lost.
     */
    private void signOut() {
        say("Signing out…");
        google.authorize(request()).addOnSuccessListener(answer -> {
            if (answer.hasResolution() || !isEnough(answer)) {
                say("You are not signed in.");
                return;
            }
            String token = answer.getAccessToken();
            WORK.execute(() -> {
                String address = Door.gmailAddress(token);
                if (address == null) {
                    onScreen(() -> say(STILL_IN));
                    return;
                }
                google.revokeAccess(RevokeAccessRequest.builder().setAccount(new Account(address, "com.google"))
                        .setScopes(List.of(READ_AND_ARCHIVE)).build())
                        .addOnSuccessListener(done -> lookIfOut()).addOnFailureListener(no -> say(STILL_IN));
            });
        }).addOnFailureListener(no -> say(STILL_IN));
    }

    private void lookIfOut() {
        google.authorize(request())
                .addOnSuccessListener(answer -> say(answer.hasResolution() ? "Signed out. The access is gone." : STILL_IN))
                .addOnFailureListener(no -> say("Google took the sign-out, but it could not be checked. Look at "
                        + "myaccount.google.com/connections."));
    }

    private void tellWhy(Exception fault) {
        if (!(fault instanceof ApiException no)) {
            say("Google's sign-in failed: " + fault.getClass().getSimpleName());
            return;
        }
        String meaning = switch (no.getStatusCode()) {
            case 7 -> "No internet.";
            case 10 -> "Google does not know this app. The name or the fingerprint in the Google project is not right.";
            case 16 -> "It was cancelled.";
            default -> "";
        };
        say("Google's sign-in failed, number " + no.getStatusCode() + ". " + meaning);
    }

    private void say(String words) {
        if (!isDestroyed()) {
            said.setText(words);
        }
    }
}
