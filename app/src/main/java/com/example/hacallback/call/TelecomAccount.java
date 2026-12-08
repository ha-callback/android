package com.example.hacallback.call;

import android.telecom.PhoneAccount;
import androidx.annotation.Nullable;
import androidx.core.telecom.CallsManager;

/**
 * The phone account core-telecom registered for this app. core-telecom keeps
 * it internal (Kotlin can't see it; Java can), and reading it back from
 * Telecom needs READ_PHONE_NUMBERS on newer Android. Checked by the compiler
 * on every core-telecom update.
 */
final class TelecomAccount {
    private TelecomAccount() {}

    @Nullable
    static PhoneAccount registered(CallsManager manager) {
        return manager.getBuiltPhoneAccount$core_telecom_release();
    }
}
