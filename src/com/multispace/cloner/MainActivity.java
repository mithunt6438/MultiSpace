package com.multispace.cloner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import android.provider.Settings;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * MultiSpace: Clean, ad-free dual/multi-space app cloner built on Android's official
 * Work Profile API (DevicePolicyManager + LauncherApps).
 *
 * Works with WhatsApp, Facebook, Upstox, and any Play Store app with zero repackaging,
 * full data isolation, and Play Integrity compatibility.
 */
public class MainActivity extends Activity {

    public static final String EXTRA_JUST_PROVISIONED = "just_provisioned";
    public static final String EXTRA_LAUNCH_PKG = "launch_clone_pkg";
    public static final String EXTRA_CLONE_PKG = "clone_pkg";
    public static final String ACTION_LAUNCH_CLONE = "com.multispace.cloner.ACTION_LAUNCH_CLONE";
    public static final String ACTION_CLONE_PKG = "com.multispace.cloner.ACTION_CLONE_PKG";
    private static final String ACTION_INSTALL_RESULT = "com.multispace.cloner.ACTION_INSTALL_RESULT";
    private static final int REQ_PROVISION_PROFILE = 1001;

    private static final int TAB_CLONE_SPACE = 0;
    private static final int TAB_ALL_APPS = 1;

    private static final class AppEntry {
        final String label;
        final String packageName;
        final Drawable icon;
        final ComponentName component;
        final UserHandle user;
        final boolean inCloneSpace;
        final boolean hidden;

        AppEntry(
                String label,
                String packageName,
                Drawable icon,
                ComponentName component,
                UserHandle user,
                boolean inCloneSpace,
                boolean hidden) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
            this.component = component;
            this.user = user;
            this.inCloneSpace = inCloneSpace;
            this.hidden = hidden;
        }
    }

    private DevicePolicyManager dpm;
    private UserManager userManager;
    private LauncherApps launcherApps;
    private PackageManager pm;
    private ComponentName adminComponent;

    private boolean isInsideCloneProfile;
    private boolean userPickedTab = false;
    private boolean installReceiverRegistered = false;
    private int currentTab = TAB_ALL_APPS;
    private String searchQuery = "";

    private final BroadcastReceiver installResultReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(confirm);
                }
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                Toast.makeText(MainActivity.this, "Cloned successfully!", Toast.LENGTH_SHORT).show();
                refreshState();
            } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                Toast.makeText(MainActivity.this, "Install cancelled.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(MainActivity.this,
                        "Install failed (" + status + ")" + (msg != null ? ": " + msg : ""),
                        Toast.LENGTH_LONG).show();
            }
        }
    };

    private TextView tvStatus;
    private Button btnPrimaryAction;
    private Button btnPlayStore;
    private Button btnDestroy;
    private Button btnTabClone;
    private Button btnTabAll;
    private EditText etSearch;
    private TextView tvEmpty;

    private final List<AppEntry> cloneApps = new ArrayList<>();
    private final List<AppEntry> personalApps = new ArrayList<>();
    private final List<AppEntry> visibleApps = new ArrayList<>();
    private AppListAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        userManager = (UserManager) getSystemService(Context.USER_SERVICE);
        launcherApps = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
        pm = getPackageManager();
        adminComponent = SpaceAdminReceiver.getComponentName(this);

        isInsideCloneProfile = dpm != null && dpm.isProfileOwnerApp(getPackageName());
        currentTab = TAB_ALL_APPS;

        if (isInsideCloneProfile && dpm != null) {
            setupCrossProfileCloning(this, dpm, adminComponent);
        }
        registerInstallReceiver();

        if (handleShortcutLaunch(getIntent())) {
            return;
        }

        // When opened from the Personal home screen and Clone Space is active,
        // jump straight into the Clone Space copy where Profile Owner APIs work.
        if (!isInsideCloneProfile && launcherApps != null) {
            UserHandle work = getWorkProfileHandle();
            if (work != null && !isWorkProfilePaused(work)) {
                try {
                    List<LauncherActivityInfo> list = launcherApps.getActivityList(getPackageName(), work);
                    if (!list.isEmpty()) {
                        launcherApps.startMainActivity(list.get(0).getComponentName(), work, null, null);
                        finish();
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        }

        setContentView(buildUi());

        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_JUST_PROVISIONED, false)) {
            Toast.makeText(this, "Clone Space created! Tap any app to clone it.", Toast.LENGTH_LONG).show();
        }
        refreshState();
        handleCloneIntent(getIntent());
    }

    @Override
    protected void onDestroy() {
        if (installReceiverRegistered) {
            try {
                unregisterReceiver(installResultReceiver);
            } catch (Exception ignored) {
            }
            installReceiverRegistered = false;
        }
        super.onDestroy();
    }

    private void registerInstallReceiver() {
        if (installReceiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(ACTION_INSTALL_RESULT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(installResultReceiver, filter);
        }
        installReceiverRegistered = true;
    }

    public static void setupCrossProfileCloning(Context context, DevicePolicyManager dpm, ComponentName admin) {
        try {
            ComponentName trigger = new ComponentName(context.getPackageName(), CloneTriggerActivity.class.getName());
            context.getPackageManager().setComponentEnabledSetting(
                    trigger,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            IntentFilter cf = new IntentFilter(ACTION_CLONE_PKG);
            cf.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addCrossProfileIntentFilter(
                    admin, cf, DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!handleShortcutLaunch(intent)) {
            refreshState();
            handleCloneIntent(intent);
        }
    }

    private void handleCloneIntent(Intent intent) {
        if (intent == null || !isInsideCloneProfile) {
            return;
        }
        String pkg = intent.getStringExtra(EXTRA_CLONE_PKG);
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        intent.removeExtra(EXTRA_CLONE_PKG);
        String label = pkg;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            label = pm.getApplicationLabel(ai).toString();
        } catch (Exception ignored) {
        }
        installIntoCloneSpace(pkg, label);
    }

    private boolean handleShortcutLaunch(Intent intent) {
        if (intent == null) {
            return false;
        }
        String pkg = intent.getStringExtra(EXTRA_LAUNCH_PKG);
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        UserHandle target = isInsideCloneProfile ? Process.myUserHandle() : getWorkProfileHandle();
        if (target != null && launcherApps != null) {
            try {
                List<LauncherActivityInfo> list = launcherApps.getActivityList(pkg, target);
                if (!list.isEmpty()) {
                    launcherApps.startMainActivity(list.get(0).getComponentName(), target, null, null);
                    finish();
                    return true;
                }
            } catch (Exception e) {
                Toast.makeText(this, "Launch failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
        Toast.makeText(this, "Cloned app not found: " + pkg, Toast.LENGTH_SHORT).show();
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshState();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PROVISION_PROFILE) {
            if (resultCode == RESULT_OK) {
                Toast.makeText(this, "Clone Space ready!", Toast.LENGTH_SHORT).show();
            } else {
                boolean hasOtherProfile = userManager != null && userManager.getUserProfiles().size() > 1;
                Toast.makeText(this,
                        hasOtherProfile
                                ? "Clone Space setup cancelled (Android allows one Work Profile per device)"
                                : "Clone Space setup cancelled",
                        Toast.LENGTH_LONG).show();
            }
            refreshState();
        }
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B1120"));

        // Header card
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(Color.parseColor("#111827"));
        int hp = dp(16);
        header.setPadding(hp, dp(36), hp, dp(14));
        root.addView(header);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(titleRow);

        TextView title = new TextView(this);
        title.setText(isInsideCloneProfile ? "MultiSpace  •  Clone Space" : "MultiSpace");
        title.setTextColor(Color.parseColor("#F9FAFB"));
        title.setTextSize(21);
        title.setTypeface(null, Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(this);
        badge.setText(isInsideCloneProfile ? "CLONE PROFILE" : "AD-FREE");
        badge.setTextSize(10);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(Color.WHITE);
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        badge.setBackground(roundRect(isInsideCloneProfile ? "#059669" : "#2563EB", 12));
        titleRow.addView(badge);

        tvStatus = new TextView(this);
        tvStatus.setTextSize(12);
        tvStatus.setTextColor(Color.parseColor("#94A3B8"));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(6);
        header.addView(tvStatus, sp);

        // Action row
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(10);
        header.addView(actionRow, ap);

        btnPrimaryAction = makeButton("Create Clone Space", "#2563EB");
        btnPrimaryAction.setOnClickListener(v -> onPrimaryAction());
        actionRow.addView(btnPrimaryAction, weightLp(1f, 0, 4));

        btnPlayStore = makeButton("Play Store", "#059669");
        btnPlayStore.setOnClickListener(v -> openPlayStore());
        actionRow.addView(btnPlayStore, weightLp(0.8f, 4, 4));

        btnDestroy = makeButton("Remove", "#DC2626");
        btnDestroy.setOnClickListener(v -> confirmRemoveCloneSpace());
        actionRow.addView(btnDestroy, weightLp(0.65f, 4, 0));

        // Tabs
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(12), dp(10), dp(12), dp(6));
        root.addView(tabRow);

        btnTabClone = makeButton("Clone Space (0)", "#1F2937");
        btnTabAll = makeButton("Clone Apps (0)", "#2563EB");
        btnTabClone.setOnClickListener(v -> { userPickedTab = true; switchTab(TAB_CLONE_SPACE); });
        btnTabAll.setOnClickListener(v -> { userPickedTab = true; switchTab(TAB_ALL_APPS); });
        tabRow.addView(btnTabClone, weightLp(1f, 0, 4));
        tabRow.addView(btnTabAll, weightLp(1f, 4, 0));

        // Search box
        etSearch = new EditText(this);
        etSearch.setHint("Search apps (WhatsApp, Facebook, Upstox...)");
        etSearch.setHintTextColor(Color.parseColor("#64748B"));
        etSearch.setTextColor(Color.parseColor("#F8FAFC"));
        etSearch.setTextSize(14);
        etSearch.setSingleLine(true);
        etSearch.setBackground(roundRect("#1E293B", 10));
        etSearch.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.setMargins(dp(12), dp(4), dp(12), dp(8));
        root.addView(etSearch, etLp);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s.toString().trim().toLowerCase(Locale.US);
                applyFilter();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        // Empty hint
        tvEmpty = new TextView(this);
        tvEmpty.setTextColor(Color.parseColor("#94A3B8"));
        tvEmpty.setTextSize(13);
        tvEmpty.setGravity(Gravity.CENTER);
        tvEmpty.setPadding(dp(20), dp(24), dp(20), dp(24));
        tvEmpty.setVisibility(View.GONE);
        root.addView(tvEmpty);

        // App list
        ListView listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(dp(6));
        listView.setPadding(dp(12), 0, dp(12), dp(16));
        listView.setClipToPadding(false);
        adapter = new AppListAdapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return root;
    }

    private void switchTab(int tab) {
        currentTab = tab;
        btnTabClone.setBackground(roundRect(tab == TAB_CLONE_SPACE ? "#2563EB" : "#1E293B", 8));
        btnTabAll.setBackground(roundRect(tab == TAB_ALL_APPS ? "#2563EB" : "#1E293B", 8));
        applyFilter();
    }

    private boolean isWorkProfilePaused(UserHandle work) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && userManager != null && work != null) {
            try {
                return userManager.isQuietModeEnabled(work);
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private UserHandle getWorkProfileHandle() {
        UserHandle self = Process.myUserHandle();
        List<UserHandle> profiles = userManager.getUserProfiles();
        for (UserHandle uh : profiles) {
            if (!uh.equals(self)) {
                try {
                    if (launcherApps != null
                            && !launcherApps.getActivityList(getPackageName(), uh).isEmpty()) {
                        return uh;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private void refreshState() {
        isInsideCloneProfile = dpm != null && dpm.isProfileOwnerApp(getPackageName());
        UserHandle workProfile = isInsideCloneProfile ? Process.myUserHandle() : getWorkProfileHandle();

        if (isInsideCloneProfile && dpm != null) {
            setupCrossProfileCloning(this, dpm, adminComponent);
            tvStatus.setText("Clone Space active (Profile Owner). Tap Clone next to any app to install a genuine isolated copy.");
            btnPrimaryAction.setText("Refresh");
            btnPrimaryAction.setBackground(roundRect("#2563EB", 8));
            btnPlayStore.setVisibility(View.VISIBLE);
            btnDestroy.setVisibility(View.VISIBLE);
        } else if (workProfile != null) {
            tvStatus.setText("Clone Space is active! Tap Clone next to any app (auto-switches to Clone Space) or open Clone Manager.");
            btnPrimaryAction.setText("Open Clone Manager");
            btnPrimaryAction.setBackground(roundRect("#059669", 8));
            btnPlayStore.setVisibility(View.VISIBLE);
            btnDestroy.setVisibility(View.GONE);
        } else {
            tvStatus.setText("No Clone Space yet. Tap 'Create Clone Space' to set up Android's official isolated Work Profile (zero repackaging, works with Upstox & WhatsApp).");
            btnPrimaryAction.setText("Create Clone Space");
            btnPrimaryAction.setBackground(roundRect("#2563EB", 8));
            btnPlayStore.setVisibility(View.GONE);
            btnDestroy.setVisibility(View.GONE);
        }

        loadApps(workProfile);
        if (!userPickedTab) {
            currentTab = (isInsideCloneProfile && !cloneApps.isEmpty()) ? TAB_CLONE_SPACE : TAB_ALL_APPS;
        }
        btnTabClone.setText("Clone Space (" + cloneApps.size() + ")");
        btnTabAll.setText("Clone Apps (" + personalApps.size() + ")");
        switchTab(currentTab);
    }

    private void loadApps(UserHandle workProfile) {
        cloneApps.clear();
        personalApps.clear();
        Set<String> clonedPkgs = new HashSet<>();

        // Cloned / Work Profile apps
        if (workProfile != null && launcherApps != null) {
            try {
                List<LauncherActivityInfo> list = launcherApps.getActivityList(null, workProfile);
                for (LauncherActivityInfo info : list) {
                    String pkg = info.getComponentName().getPackageName();
                    if (pkg.equals(getPackageName())) {
                        continue;
                    }
                    clonedPkgs.add(pkg);
                    boolean hidden = false;
                    if (isInsideCloneProfile && dpm != null) {
                        try {
                            hidden = dpm.isApplicationHidden(adminComponent, pkg);
                        } catch (Exception ignored) {
                        }
                    }
                    cloneApps.add(new AppEntry(
                            info.getLabel().toString(),
                            pkg,
                            info.getBadgedIcon(0),
                            info.getComponentName(),
                            workProfile,
                            true,
                            hidden));
                }
            } catch (Exception ignored) {
            }
        }

        // Apps available to clone (include MATCH_UNINSTALLED_PACKAGES inside Clone Space
        // so apps installed in Personal Space appear ready to clone via installExistingPackage)
        int flags = isInsideCloneProfile
                ? (PackageManager.GET_META_DATA | PackageManager.MATCH_UNINSTALLED_PACKAGES)
                : PackageManager.GET_META_DATA;
        List<ApplicationInfo> installed = pm.getInstalledApplications(flags);
        for (ApplicationInfo ai : installed) {
            String pkg = ai.packageName;
            if (pkg.equals(getPackageName())) {
                continue;
            }
            boolean isUserApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            boolean isPopular = pkg.contains("whatsapp") || pkg.contains("facebook")
                    || pkg.contains("upstox") || pkg.contains("instagram")
                    || pkg.contains("telegram") || pkg.contains("twitter")
                    || pkg.contains("chrome") || pkg.contains("v380");
            if (!isUserApp && !isPopular && !clonedPkgs.contains(pkg)) {
                continue;
            }
            String label = pm.getApplicationLabel(ai).toString();
            Drawable icon = pm.getApplicationIcon(ai);
            ComponentName cn = null;
            Intent li = pm.getLaunchIntentForPackage(pkg);
            if (li != null) {
                cn = li.getComponent();
            }
            personalApps.add(new AppEntry(
                    label,
                    pkg,
                    icon,
                    cn,
                    Process.myUserHandle(),
                    clonedPkgs.contains(pkg),
                    false));
        }

        Comparator<AppEntry> byLabel = (a, b) -> a.label.compareToIgnoreCase(b.label);
        Collections.sort(cloneApps, byLabel);
        Collections.sort(personalApps, byLabel);
    }

    private void applyFilter() {
        visibleApps.clear();
        List<AppEntry> source = (currentTab == TAB_CLONE_SPACE) ? cloneApps : personalApps;
        for (AppEntry e : source) {
            if (searchQuery.isEmpty()
                    || e.label.toLowerCase(Locale.US).contains(searchQuery)
                    || e.packageName.toLowerCase(Locale.US).contains(searchQuery)) {
                visibleApps.add(e);
            }
        }
        adapter.notifyDataSetChanged();

        if (visibleApps.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            if (currentTab == TAB_CLONE_SPACE) {
                tvEmpty.setText(getWorkProfileHandle() == null && !isInsideCloneProfile
                        ? "Tap 'Create Clone Space' above to activate your isolated workspace."
                        : "No cloned apps yet. Open 'Clone Apps' tab or tap 'Play Store' to install WhatsApp, Facebook, or Upstox inside Clone Space.");
            } else {
                tvEmpty.setText("No matching apps found.");
            }
        } else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    private void onPrimaryAction() {
        if (isInsideCloneProfile) {
            refreshState();
            Toast.makeText(this, "Refreshed", Toast.LENGTH_SHORT).show();
            return;
        }
        UserHandle work = getWorkProfileHandle();
        if (work != null) {
            // Launch the Clone Space copy of MultiSpace where Profile Owner APIs are active
            try {
                List<LauncherActivityInfo> list = launcherApps.getActivityList(getPackageName(), work);
                if (!list.isEmpty()) {
                    launcherApps.startMainActivity(list.get(0).getComponentName(), work, null, null);
                    return;
                }
            } catch (Exception e) {
                Toast.makeText(this, "Could not launch Clone Space manager: " + e.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, "MultiSpace not found inside Clone Space", Toast.LENGTH_SHORT).show();
            return;
        }
        startProvisioning();
    }

    private void startProvisioning() {
        if (!pm.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)) {
            Toast.makeText(this, "This device does not support Android Work Profiles.", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE);
        intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, adminComponent);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true);
        }
        if (intent.resolveActivity(pm) != null) {
            startActivityForResult(intent, REQ_PROVISION_PROFILE);
        } else {
            Toast.makeText(this, "Work Profile provisioning is unavailable on this device.", Toast.LENGTH_LONG).show();
        }
    }

    private void openPlayStore() {
        openPlayStoreForPackage(null);
    }

    private void openPlayStoreForPackage(String pkg) {
        if (!isInsideCloneProfile && pkg == null && launcherApps != null) {
            UserHandle work = getWorkProfileHandle();
            if (work != null) {
                try {
                    List<LauncherActivityInfo> list = launcherApps.getActivityList("com.android.vending", work);
                    if (!list.isEmpty()) {
                        launcherApps.startMainActivity(list.get(0).getComponentName(), work, null, null);
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setData(Uri.parse(pkg == null
                    ? "https://play.google.com/store"
                    : "market://details?id=" + pkg));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Play Store not available: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void handleAppAction(AppEntry entry) {
        if (currentTab == TAB_CLONE_SPACE) {
            launchApp(entry);
            return;
        }
        // In Clone Apps tab
        if (entry.inCloneSpace) {
            for (AppEntry c : cloneApps) {
                if (c.packageName.equals(entry.packageName)) {
                    launchApp(c);
                    return;
                }
            }
        }
        if (isInsideCloneProfile && dpm != null) {
            installIntoCloneSpace(entry.packageName, entry.label);
        } else {
            UserHandle work = getWorkProfileHandle();
            if (work == null) {
                Toast.makeText(this, "Create Clone Space first!", Toast.LENGTH_SHORT).show();
                startProvisioning();
                return;
            }
            if (isWorkProfilePaused(work)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && userManager != null) {
                    try {
                        userManager.requestQuietModeEnabled(false, work);
                    } catch (Exception ignored) {
                    }
                }
                Toast.makeText(this, "Enabling Clone Space — please try again in a second.", Toast.LENGTH_LONG).show();
                return;
            }
            // Try direct one-tap cross-profile clone into Clone Space
            Intent trigger = new Intent(ACTION_CLONE_PKG);
            trigger.addCategory(Intent.CATEGORY_DEFAULT);
            trigger.putExtra(EXTRA_CLONE_PKG, entry.packageName);
            trigger.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (trigger.resolveActivity(pm) != null) {
                try {
                    startActivity(trigger);
                    return;
                } catch (Exception ignored) {
                }
            }
            Toast.makeText(this, "Opening Clone Space — tap Clone on " + entry.label, Toast.LENGTH_SHORT).show();
            onPrimaryAction();
        }
    }

    private void installIntoCloneSpace(String pkg, String label) {
        // 1. Best path: DevicePolicyManager.installExistingPackage (silent, 100% genuine)
        String failReason = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dpm != null) {
            try {
                boolean ok = dpm.installExistingPackage(adminComponent, pkg);
                if (ok) {
                    Toast.makeText(this, "Cloned " + label + " into Clone Space!", Toast.LENGTH_SHORT).show();
                    userPickedTab = true;
                    currentTab = TAB_CLONE_SPACE;
                    refreshState();
                    return;
                }
                failReason = "System declined direct copy for " + label + ".";
            } catch (Exception e) {
                failReason = e.getMessage();
            }
        }

        // 2. Fallback: Genuine unmodified APK split copy via PackageInstaller session
        if (trySessionCopyInstall(pkg, label)) {
            return;
        }

        // 3. Clean fallback: Play Store inside Clone Space
        new AlertDialog.Builder(this)
                .setTitle("Install " + label + " in Clone Space")
                .setMessage((failReason != null ? failReason + "\n\n" : "")
                        + "Tap Play Store below to install the official genuine copy of " + label + " directly inside Clone Space.")
                .setPositiveButton("Open Play Store", (d, w) -> openPlayStoreForPackage(pkg))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean trySessionCopyInstall(String pkg, String label) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !pm.canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow 'Install unknown apps' for Clone Space MultiSpace, then tap Clone again.", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
            return true;
        }
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            List<File> apkFiles = new ArrayList<>();
            if (ai.sourceDir != null) {
                File f = new File(ai.sourceDir);
                if (f.exists() && f.canRead()) {
                    apkFiles.add(f);
                }
            }
            if (ai.splitSourceDirs != null) {
                for (String s : ai.splitSourceDirs) {
                    if (s != null) {
                        File f = new File(s);
                        if (f.exists() && f.canRead()) {
                            apkFiles.add(f);
                        }
                    }
                }
            }
            if (apkFiles.isEmpty()) {
                return false;
            }
            PackageInstaller installer = pm.getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(pkg);
            int sessionId = installer.createSession(params);
            PackageInstaller.Session session = installer.openSession(sessionId);
            byte[] buf = new byte[65536];
            for (File f : apkFiles) {
                try (InputStream in = new FileInputStream(f);
                     OutputStream out = session.openWrite(f.getName(), 0, f.length())) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                    session.fsync(out);
                }
            }
            Intent cb = new Intent(ACTION_INSTALL_RESULT);
            cb.setPackage(getPackageName());
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                piFlags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(this, sessionId, cb, piFlags);
            Toast.makeText(this, "Preparing genuine copy of " + label + "...", Toast.LENGTH_SHORT).show();
            session.commit(pi.getIntentSender());
            session.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void launchApp(AppEntry entry) {
        if (entry.component == null) {
            Toast.makeText(this, "No launch activity for " + entry.label, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (launcherApps != null) {
                launcherApps.startMainActivity(entry.component, entry.user, null, null);
            } else {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.setComponent(entry.component);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Launch failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showCloneOptions(AppEntry entry) {
        if (!isInsideCloneProfile || dpm == null) {
            new AlertDialog.Builder(this)
                    .setTitle(entry.label + " (Clone)")
                    .setItems(new String[]{"Open", "Add Shortcut to Home Screen"}, (d, which) -> {
                        if (which == 0) {
                            launchApp(entry);
                        } else if (which == 1) {
                            addHomeShortcut(entry);
                        }
                    })
                    .show();
            return;
        }
        String freezeLabel = entry.hidden ? "Unfreeze App" : "Freeze App (Save RAM/Battery)";
        new AlertDialog.Builder(this)
                .setTitle(entry.label)
                .setItems(new String[]{
                        "Open",
                        "Add Shortcut to Home Screen",
                        freezeLabel,
                        "Uninstall from Clone Space"
                }, (d, which) -> {
                    if (which == 0) {
                        launchApp(entry);
                    } else if (which == 1) {
                        addHomeShortcut(entry);
                    } else if (which == 2) {
                        try {
                            dpm.setApplicationHidden(adminComponent, entry.packageName, !entry.hidden);
                            Toast.makeText(this,
                                    !entry.hidden ? "Frozen " + entry.label : "Unfrozen " + entry.label,
                                    Toast.LENGTH_SHORT).show();
                            refreshState();
                        } catch (Exception e) {
                            Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    } else if (which == 3) {
                        Intent del = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + entry.packageName));
                        startActivity(del);
                    }
                })
                .show();
    }

    private void addHomeShortcut(AppEntry entry) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(this, "Pinned shortcuts require Android 8.0+", Toast.LENGTH_SHORT).show();
            return;
        }
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            Toast.makeText(this, "Home screen launcher does not support pinned shortcuts.", Toast.LENGTH_LONG).show();
            return;
        }
        Intent launchIntent = new Intent(this, MainActivity.class);
        launchIntent.setAction(ACTION_LAUNCH_CLONE);
        launchIntent.putExtra(EXTRA_LAUNCH_PKG, entry.packageName);
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        String shortLabel = entry.label + " (Clone)";
        Bitmap bmp = drawableToBitmap(entry.icon, dp(64));
        ShortcutInfo shortcut = new ShortcutInfo.Builder(this, "clone_" + entry.packageName)
                .setShortLabel(shortLabel)
                .setLongLabel(shortLabel)
                .setIcon(Icon.createWithBitmap(bmp))
                .setIntent(launchIntent)
                .build();
        boolean requested = sm.requestPinShortcut(shortcut, null);
        if (requested) {
            Toast.makeText(this, "Shortcut prompt sent for " + shortLabel, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Could not create shortcut.", Toast.LENGTH_SHORT).show();
        }
    }

    private Bitmap drawableToBitmap(Drawable drawable, int sizePx) {
        Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (drawable != null) {
            drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            drawable.draw(canvas);
        }
        return bitmap;
    }

    private void confirmRemoveCloneSpace() {
        if (!isInsideCloneProfile || dpm == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Remove Clone Space?")
                .setMessage("This will permanently wipe all cloned apps and their isolated data inside Clone Space. Your Personal Space apps will NOT be affected.")
                .setPositiveButton("Remove", (d, w) -> dpm.wipeData(0))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private final class AppListAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleApps.size(); }
        @Override public Object getItem(int position) { return visibleApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final AppEntry item = visibleApps.get(position);

            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(roundRect("#1E293B", 10));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));

            ImageView iv = new ImageView(MainActivity.this);
            iv.setImageDrawable(item.icon);
            row.addView(iv, new LinearLayout.LayoutParams(dp(42), dp(42)));

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(12);
            tlp.rightMargin = dp(8);
            row.addView(texts, tlp);

            TextView tvName = new TextView(MainActivity.this);
            tvName.setText(item.label);
            tvName.setTextColor(Color.parseColor("#F8FAFC"));
            tvName.setTextSize(15);
            tvName.setTypeface(null, Typeface.BOLD);
            texts.addView(tvName);

            TextView tvPkg = new TextView(MainActivity.this);
            tvPkg.setText(item.packageName);
            tvPkg.setTextColor(Color.parseColor("#94A3B8"));
            tvPkg.setTextSize(11);
            texts.addView(tvPkg);

            Button btn = new Button(MainActivity.this);
            btn.setAllCaps(false);
            btn.setTextSize(12);
            btn.setTextColor(Color.WHITE);
            btn.setPadding(dp(12), dp(6), dp(12), dp(6));

            if (currentTab == TAB_CLONE_SPACE) {
                Button btnShortcut = new Button(MainActivity.this);
                btnShortcut.setText("+ Home");
                btnShortcut.setAllCaps(false);
                btnShortcut.setTextSize(11);
                btnShortcut.setTextColor(Color.WHITE);
                btnShortcut.setBackground(roundRect("#7C3AED", 8));
                btnShortcut.setPadding(dp(8), dp(4), dp(8), dp(4));
                btnShortcut.setOnClickListener(v -> addHomeShortcut(item));
                LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
                scLp.rightMargin = dp(6);
                row.addView(btnShortcut, scLp);

                btn.setText(item.hidden ? "Frozen" : "Open");
                btn.setBackground(roundRect(item.hidden ? "#475569" : "#059669", 8));
                btn.setOnClickListener(v -> showCloneOptions(item));
            } else if (item.inCloneSpace) {
                btn.setText("Cloned ✓");
                btn.setBackground(roundRect("#059669", 8));
                btn.setOnClickListener(v -> handleAppAction(item));
            } else {
                btn.setText("Clone");
                btn.setBackground(roundRect("#2563EB", 8));
                btn.setOnClickListener(v -> handleAppAction(item));
            }
            row.addView(btn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));

            row.setOnClickListener(v -> {
                if (currentTab == TAB_CLONE_SPACE) {
                    launchApp(item);
                } else {
                    handleAppAction(item);
                }
            });
            row.setOnLongClickListener(v -> {
                if (currentTab == TAB_CLONE_SPACE) {
                    showCloneOptions(item);
                    return true;
                }
                return false;
            });
            return row;
        }
    }

    private Button makeButton(String text, String hexColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackground(roundRect(hexColor, 8));
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        return b;
    }

    private GradientDrawable roundRect(String hex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(hex));
        gd.setCornerRadius(dp(radiusDp));
        return gd;
    }

    private LinearLayout.LayoutParams weightLp(float weight, int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), weight);
        lp.leftMargin = dp(leftDp);
        lp.rightMargin = dp(rightDp);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
