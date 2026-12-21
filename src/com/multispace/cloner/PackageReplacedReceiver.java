package com.multispace.cloner;

import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Re-enables cross-profile one-tap cloning after an app update or device reboot
 * when running as Profile Owner inside Clone Space.
 */
public class PackageReplacedReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        DevicePolicyManager dpm =
                (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm != null && dpm.isProfileOwnerApp(context.getPackageName())) {
            MainActivity.setupCrossProfileCloning(
                    context, dpm, SpaceAdminReceiver.getComponentName(context));
        }
    }
}
