package com.multispace.cloner;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/**
 * DeviceAdminReceiver that owns the isolated Android Work Profile ("Clone Space").
 */
public class SpaceAdminReceiver extends DeviceAdminReceiver {

    public static ComponentName getComponentName(Context context) {
        return new ComponentName(context.getApplicationContext(), SpaceAdminReceiver.class);
    }

    @Override
    public void onProfileProvisioningComplete(Context context, Intent intent) {
        DevicePolicyManager dpm =
                (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null) {
            return;
        }
        ComponentName admin = getComponentName(context);
        try {
            dpm.setProfileName(admin, "Clone Space");
            dpm.setProfileEnabled(admin);
            MainActivity.setupCrossProfileCloning(context, dpm, admin);
        } catch (SecurityException ignored) {
        }

        Intent launch = new Intent(context, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        launch.putExtra(MainActivity.EXTRA_JUST_PROVISIONED, true);
        context.startActivity(launch);
    }

    @Override
    public void onEnabled(Context context, Intent intent) {
        Toast.makeText(context, "MultiSpace admin enabled", Toast.LENGTH_SHORT).show();
    }
}
