package uk.smti.guard;

import android.net.Uri;
import android.telecom.CallRedirectionService;
import android.telecom.PhoneAccountHandle;

/**
 * Dial codes as a plain number: type the code and press call. If the number is one of the codes, the call is
 * cancelled and the code runs; any other number goes out untouched, at once. Emergency calls never come here.
 * Needs the "call redirection" permission, given once on the phone (Android 10+).
 */
public class CallCodeService extends CallRedirectionService {

    @Override
    public void onPlaceCall(Uri handle, PhoneAccountHandle account, boolean allowInteractiveResponse) {
        boolean code = false;
        try {
            String number = handle == null ? null : handle.getSchemeSpecificPart();
            code = number != null && DialCodeReceiver.handle(this, number, null);
        } catch (Throwable ignored) {
            // never hold up a real call
        }
        if (code) cancelCall();
        else placeCallUnmodified();
    }
}
