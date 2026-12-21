package com.multispace.cloner;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Trampoline enabled ONLY inside Clone Space (Work Profile) so Personal MultiSpace
 * can trigger one-tap cloning directly across the profile boundary.
 */
public class CloneTriggerActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        if (in != null) {
            String pkg = in.getStringExtra(MainActivity.EXTRA_CLONE_PKG);
            if (pkg != null && !pkg.isEmpty()) {
                Intent fwd = new Intent(this, MainActivity.class);
                fwd.setAction(MainActivity.ACTION_CLONE_PKG);
                fwd.putExtra(MainActivity.EXTRA_CLONE_PKG, pkg);
                fwd.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(fwd);
            }
        }
        finish();
    }
}
