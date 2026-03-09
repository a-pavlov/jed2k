/*
 * Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 * Copyright (c) 2011-2015, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package org.dkf.jmule.activities;
import android.Manifest;
import android.app.Dialog;
import android.app.Fragment;
import android.app.FragmentTransaction;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.IBinder;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import org.apache.commons.io.IOUtils;
import org.dkf.jed2k.EMuleLink;
import org.dkf.jed2k.exception.JED2KException;
import org.dkf.jed2k.protocol.kad.KadNodesDat;
import org.dkf.jed2k.protocol.server.ServerMet;
import org.dkf.jmule.AndroidPlatform;
import org.dkf.jmule.ConfigurationManager;
import org.dkf.jmule.Constants;
import org.dkf.jmule.ED2KService;
import org.dkf.jmule.Engine;
import org.dkf.jmule.Platforms;
import org.dkf.jmule.R;
import org.dkf.jmule.StoragePicker;
import org.dkf.jmule.activities.internal.MainController;
import org.dkf.jmule.dialogs.HandpickedCollectionDownloadDialog;
import org.dkf.jmule.dialogs.SDPermissionDialog;
import org.dkf.jmule.dialogs.YesNoDialog;
import org.dkf.jmule.fragments.MainFragment;
import org.dkf.jmule.fragments.SearchFragment;
import org.dkf.jmule.fragments.ServersFragment;
import org.dkf.jmule.fragments.TransfersFragment;
import org.dkf.jmule.fragments.TransfersFragment.TransferStatus;
import org.dkf.jmule.util.DangerousPermissionsChecker;
import org.dkf.jmule.util.UIUtils;
import org.dkf.jmule.views.AbstractActivity;
import org.dkf.jmule.views.AbstractDialog;
import org.dkf.jmule.views.preference.StoragePreference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedList;
import java.util.List;
import java.util.Stack;
public class MainActivity extends AbstractActivity implements
        AbstractDialog.OnDialogClickListener,
        DialogInterface.OnClickListener,
        ServiceConnection,
        ActivityCompat.OnRequestPermissionsResultCallback {
    private static final Logger log = LoggerFactory.getLogger(MainActivity.class);
    private static final String FRAGMENTS_STACK_KEY = "fragments_stack";
    private static final String CURRENT_FRAGMENT_KEY = "current_fragment";
    private static final String LAST_BACK_DIALOG_ID = "last_back_dialog";
    private static final String SHUTDOWN_DIALOG_ID = "shutdown_dialog";
    private static boolean firstTime = true;
    private final SparseArray<DangerousPermissionsChecker> permissionsCheckers;
    private final MainController controller;
    private BottomNavigationView bottomNav;
    private SwitchCompat connectSwitch;
    private SearchFragment search;
    private ServersFragment servers;
    private TransfersFragment transfers;
    private Fragment currentFragment;
    private final Stack<Integer> fragmentsStack;
    private BroadcastReceiver mainBroadcastReceiver;
    private boolean externalStoragePermissionsRequested = false;
    private ServerMet lastLoadedServers = null;
    public MainActivity() {
        super(R.layout.activity_main);
        this.controller = new MainController(this);
        this.fragmentsStack = new Stack<>();
        this.permissionsCheckers = initPermissionsCheckers();
    }
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_SEARCH) {
            if (!(getCurrentFragment() instanceof SearchFragment)) {
                controller.switchFragment(R.id.menu_main_search);
            }
        } else {
            try {
                return super.onKeyDown(keyCode, event);
            } catch (NullPointerException e) {
                return false;
            }
        }
        return true;
    }
    @Override
    public void onBackPressed() {
        if (fragmentsStack.size() > 1) {
            try {
                fragmentsStack.pop();
                int id = fragmentsStack.peek();
                Fragment fragment = getFragmentManager().findFragmentById(id);
                switchContent(fragment, false);
            } catch (Exception e) {
                showLastBackDialog();
            }
        } else {
            showLastBackDialog();
        }
        updateHeader(getCurrentFragment());
    }
    public void shutdown() {
        finish();
        Engine.instance().shutdown();
    }
    private boolean isShutdown() {
        return isShutdown(null);
    }
    private boolean isShutdown(Intent intent) {
        if (intent == null) intent = getIntent();
        boolean result = intent != null && intent.getBooleanExtra(
                "shutdown-" + ConfigurationManager.instance().getUUIDString(), false);
        if (result) shutdown();
        return result;
    }
    @Override
    protected void initComponents(Bundle savedInstanceState) {
        if (isShutdown()) return;
        setupFragments();
        setupInitialFragment(savedInstanceState);
        onNewIntent(getIntent());
        setupBottomNav();
        setupConnectSwitch();
    }
    private static List<EMuleLink> parseCollectionContent(Context context, Uri uri) {
        InputStream inStream = null;
        List<EMuleLink> res = new LinkedList<>();
        try {
            inStream = context.getContentResolver().openInputStream(uri);
            BufferedReader reader = new BufferedReader(new InputStreamReader(inStream));
            String str;
            while ((str = reader.readLine()) != null) {
                log.info("read line from content {}", str);
                try {
                    res.add(EMuleLink.fromString(str));
                } catch (JED2KException e) {
                    log.warn("unable to parse line in collection, skip");
                }
            }
        } catch (Exception e) {
            log.error("error when reading file {}", uri);
        } finally {
            IOUtils.closeQuietly(inStream);
        }
        return res;
    }
    public void updateNavigationMenu(boolean updateAvailable) {
        // bottom nav — no drawer update needed
    }
    @Override
    protected void onNewIntent(Intent intent) {
        log.info("[main activity] on new intent {}", intent);
        if (intent == null) return;
        if (isShutdown(intent)) return;
        String action = intent.getAction();
        if (action != null && action.equals("android.intent.action.VIEW")) {
            try {
                final String uri = intent.getDataString();
                if (uri != null && uri.startsWith("content")) {
                    List<EMuleLink> links = parseCollectionContent(this, Uri.parse(uri));
                    if (!Engine.instance().isStarted()) {
                        UIUtils.showInformationDialog(this, R.string.add_collection_session_stopped_body,
                                R.string.add_collection_session_stopped_title, false, null);
                        return;
                    }
                    if (!links.isEmpty()) {
                        controller.showTransfers(TransferStatus.ALL);
                        HandpickedCollectionDownloadDialog dialog =
                                HandpickedCollectionDownloadDialog.newInstance(this, links);
                        dialog.show(getFragmentManager());
                    } else {
                        UIUtils.showInformationDialog(this, R.string.add_collection_empty,
                                R.string.add_collection_session_stopped_title, false, null);
                    }
                    return;
                }
                EMuleLink link = EMuleLink.fromString(uri);
                if (link.getType().equals(EMuleLink.LinkType.SERVER)) {
                    ServerMet sm = new ServerMet();
                    ConfigurationManager.instance().getSerializable(Constants.PREF_KEY_SERVERS_LIST, sm);
                    try {
                        sm.addServer(ServerMet.ServerMetEntry.create(link.getStringValue(),
                                (int) link.getNumberValue(), "[" + link.getStringValue() + "]", ""));
                        ConfigurationManager.instance().setSerializable(Constants.PREF_KEY_SERVERS_LIST, sm);
                        servers.setupAdapter();
                        controller.showServers();
                    } catch (JED2KException e) {
                        log.error("error adding server from link");
                    }
                } else if (link.getType().equals(EMuleLink.LinkType.SERVERS)) {
                    final String serversLink = link.getStringValue();
                    final MainActivity main = this;
                    new AsyncTask<Void, Void, ServerMet>() {
                        @Override
                        protected ServerMet doInBackground(Void... voids) {
                            try {
                                byte[] data = IOUtils.toByteArray(new URI(serversLink));
                                ByteBuffer buffer = ByteBuffer.wrap(data);
                                buffer.order(ByteOrder.LITTLE_ENDIAN);
                                ServerMet sm = new ServerMet();
                                sm.get(buffer);
                                return sm;
                            } catch (Exception e) {
                                log.error("unable to load servers");
                            }
                            return null;
                        }
                        @Override
                        protected void onPostExecute(ServerMet result) {
                            if (result != null) {
                                lastLoadedServers = result;
                                UIUtils.showYesNoDialog(main, R.string.add_servers_list_text,
                                        R.string.add_servers_list_title, main);
                            } else {
                                UIUtils.showInformationDialog(main, R.string.link_download_failed,
                                        R.string.link_download_failed, true, null);
                            }
                        }
                    }.execute();
                } else if (link.getType().equals(EMuleLink.LinkType.NODES)) {
                    final String nodesLink = link.getStringValue();
                    final MainActivity main = this;
                    new AsyncTask<Void, Void, KadNodesDat>() {
                        @Override
                        protected KadNodesDat doInBackground(Void... voids) {
                            try {
                                byte[] data = IOUtils.toByteArray(new URI(nodesLink));
                                ByteBuffer buffer = ByteBuffer.wrap(data);
                                buffer.order(ByteOrder.LITTLE_ENDIAN);
                                KadNodesDat sm = new KadNodesDat();
                                sm.get(buffer);
                                return sm;
                            } catch (Exception e) {
                                log.error("unable to load nodes dat");
                            }
                            return null;
                        }
                        @Override
                        protected void onPostExecute(KadNodesDat result) {
                            if (result != null) {
                                if (!Engine.instance().addDhtNodes(result)) {
                                    UIUtils.showInformationDialog(main, R.string.nodes_link_open_error_text,
                                            R.string.nodes_link_open_error_title, false, null);
                                }
                            } else {
                                UIUtils.showInformationDialog(main, R.string.link_download_failed,
                                        R.string.link_download_failed, true, null);
                            }
                        }
                    }.execute();
                } else if (link.getType().equals(EMuleLink.LinkType.FILE)) {
                    transfers.startTransferFromLink(intent.getDataString());
                    controller.showTransfers(TransferStatus.ALL);
                }
            } catch (JED2KException e) {
                log.error("intent get data parse error {}", e.toString());
                UIUtils.showInformationDialog(this, R.string.intent_link_parse_error,
                        R.string.add_servers_list_title, true, null);
            }
        }
        if (action != null) {
            if (action.equals(ED2KService.ACTION_SHOW_TRANSFERS)) {
                intent.setAction(null);
                controller.showTransfers(TransferStatus.ALL);
            } else if (action.equals(ED2KService.ACTION_REQUEST_SHUTDOWN)) {
                showShutdownDialog();
            }
        }
        if (intent.hasExtra(ED2KService.EXTRA_DOWNLOAD_COMPLETE_NOTIFICATION)) {
            controller.showTransfers(TransferStatus.COMPLETED);
            try {
                ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                        .cancel(Constants.NOTIFICATION_DOWNLOAD_TRANSFER_FINISHED);
                Bundle extras = intent.getExtras();
                if (extras != null && extras.containsKey(Constants.EXTRA_DOWNLOAD_COMPLETE_PATH)) {
                    String path = extras.getString(Constants.EXTRA_DOWNLOAD_COMPLETE_PATH, "");
                    File file = new File(path);
                    if (file.isFile()) {
                        // open file if needed
                    }
                }
            } catch (Exception e) {
                log.warn("Error handling download complete notification", e);
            }
        }
        if (intent.hasExtra(Constants.EXTRA_FINISH_MAIN_ACTIVITY)) {
            finish();
        }
    }
    @Override
    protected void onResume() {
        super.onResume();
        syncNavigationMenu();
        syncConnectSwitch();
        if (ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_GUI_INITIAL_SETTINGS_COMPLETE)) {
            mainResume();
        } else if (!isShutdown()) {
            controller.startWizardActivity();
        }
        registerMainBroadcastReceiver();
        if (ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_GUI_TOS_ACCEPTED)) {
            checkExternalStoragePermissions();
        }
    }
    @Override
    protected void onPause() {
        super.onPause();
        if (mainBroadcastReceiver != null) {
            try {
                unregisterReceiver(mainBroadcastReceiver);
            } catch (Exception ignored) {
            }
        }
    }
    private SparseArray<DangerousPermissionsChecker> initPermissionsCheckers() {
        SparseArray<DangerousPermissionsChecker> checkers = new SparseArray<>();
        final DangerousPermissionsChecker externalStorageChecker =
                new DangerousPermissionsChecker(this,
                        DangerousPermissionsChecker.EXTERNAL_STORAGE_PERMISSIONS_REQUEST_CODE);
        checkers.put(DangerousPermissionsChecker.EXTERNAL_STORAGE_PERMISSIONS_REQUEST_CODE,
                externalStorageChecker);
        final DangerousPermissionsChecker accessCoarseLocationChecker =
                new DangerousPermissionsChecker(this,
                        DangerousPermissionsChecker.ACCESS_COARSE_LOCATION_PERMISSIONS_REQUEST_CODE);
        checkers.put(DangerousPermissionsChecker.ACCESS_COARSE_LOCATION_PERMISSIONS_REQUEST_CODE,
                accessCoarseLocationChecker);
        return checkers;
    }
    private void registerMainBroadcastReceiver() {
        mainBroadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Constants.ACTION_NOTIFY_SDCARD_MOUNTED.equals(intent.getAction())) {
                    onNotifySdCardMounted();
                }
            }
        };
        IntentFilter bf = new IntentFilter(Constants.ACTION_NOTIFY_SDCARD_MOUNTED);
        registerReceiver(mainBroadcastReceiver, bf);
    }
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (outState != null) {
            super.onSaveInstanceState(outState);
            saveLastFragment(outState);
            saveFragmentsStack(outState);
        }
    }
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_GUI_TOS_ACCEPTED)) return;
        if (isShutdown()) return;
        checkExternalStoragePermissions();
        checkAccessCoarseLocationPermissions();
    }
    private void checkAccessCoarseLocationPermissions() {
        DangerousPermissionsChecker checker = permissionsCheckers.get(
                DangerousPermissionsChecker.ACCESS_COARSE_LOCATION_PERMISSIONS_REQUEST_CODE);
        if (checker != null && !checker.hasAskedBefore()) {
            checker.requestPermissions();
            ConfigurationManager.instance().setBoolean(
                    Constants.ASKED_FOR_ACCESS_COARSE_LOCATION_PERMISSIONS, true);
        }
    }
    private void checkExternalStoragePermissions() {
        DangerousPermissionsChecker checker = permissionsCheckers.get(
                DangerousPermissionsChecker.EXTERNAL_STORAGE_PERMISSIONS_REQUEST_CODE);
        boolean shouldShow = ActivityCompat.shouldShowRequestPermissionRationale(
                this, Manifest.permission.READ_EXTERNAL_STORAGE);
        if (shouldShow || (!externalStoragePermissionsRequested && checker != null && checker.noAccess())) {
            checker.requestPermissions();
            externalStoragePermissionsRequested = true;
        }
    }
    private void onNotifySdCardMounted() {
    }
    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
    private void saveLastFragment(Bundle outState) {
        Fragment fragment = getCurrentFragment();
        if (fragment != null) {
            getFragmentManager().putFragment(outState, CURRENT_FRAGMENT_KEY, fragment);
        }
    }
    private void mainResume() {
        checkSDPermission();
        syncNavigationMenu();
        if (firstTime) {
            firstTime = false;
            Engine.instance().startServices();
        }
    }
    private void checkSDPermission() {
        if (!AndroidPlatform.saf()) return;
        try {
            File data = Platforms.data();
            if (!AndroidPlatform.saf(data)) return;
            log.info("check write permissions for {}", data);
            if (!Platforms.fileSystem().canWrite(data) && !SDPermissionDialog.visible) {
                SDPermissionDialog dlg = SDPermissionDialog.newInstance();
                dlg.show(getFragmentManager());
            }
        } catch (Exception e) {
            log.error("Unable to detect if we have SD permissions", e);
        }
    }
    private void handleSDPermissionDialogClick(int which) {
        if (which == Dialog.BUTTON_POSITIVE) {
            StoragePicker.show(this);
        }
    }
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == StoragePicker.SELECT_FOLDER_REQUEST_CODE) {
            StoragePreference.onDocumentTreeActivityResult(this, requestCode, resultCode, data);
        } else if (!DangerousPermissionsChecker.handleOnWriteSettingsActivityResult(this)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }
    private void showLastBackDialog() {
        YesNoDialog dlg = YesNoDialog.newInstance(
                LAST_BACK_DIALOG_ID,
                R.string.minimize_application,
                R.string.are_you_sure_you_wanna_leave,
                YesNoDialog.FLAG_DISMISS_ON_OK_BEFORE_PERFORM_DIALOG_CLICK);
        dlg.show(getFragmentManager());
    }
    public void showShutdownDialog() {
        YesNoDialog dlg = YesNoDialog.newInstance(
                SHUTDOWN_DIALOG_ID,
                R.string.app_shutdown_dlg_title,
                R.string.app_shutdown_dlg_message,
                YesNoDialog.FLAG_DISMISS_ON_OK_BEFORE_PERFORM_DIALOG_CLICK);
        dlg.show(getFragmentManager());
    }
    public void onDialogClick(String tag, int which) {
        if (tag.equals(LAST_BACK_DIALOG_ID) && which == Dialog.BUTTON_POSITIVE) {
            finish();
        } else if (tag.equals(SHUTDOWN_DIALOG_ID) && which == Dialog.BUTTON_POSITIVE) {
            Engine.instance().shutdown();
            finish();
        } else if (tag.equals(SDPermissionDialog.TAG)) {
            handleSDPermissionDialogClick(which);
        }
    }
    private void setCheckedItem(int id) {
        if (bottomNav != null) {
            bottomNav.setSelectedItemId(id);
        }
    }
    private void setupFragments() {
        servers = (ServersFragment) getFragmentManager().findFragmentById(
                R.id.activity_main_fragment_servers);
        search = (SearchFragment) getFragmentManager().findFragmentById(
                R.id.activity_main_fragment_search);
        transfers = (TransfersFragment) getFragmentManager().findFragmentById(
                R.id.activity_main_fragment_transfers);
        hideFragments(getFragmentManager().beginTransaction()).commit();
    }
    private FragmentTransaction hideFragments(FragmentTransaction ts) {
        return ts.hide(search).hide(transfers).hide(servers);
    }
    private void setupInitialFragment(Bundle savedInstanceState) {
        Fragment fragment = null;
        if (savedInstanceState != null) {
            fragment = getFragmentManager().getFragment(savedInstanceState, CURRENT_FRAGMENT_KEY);
            restoreFragmentsStack(savedInstanceState);
        }
        if (fragment == null) {
            fragment = search;
            setCheckedItem(R.id.menu_main_search);
        }
        switchContent(fragment);
    }
    private void saveFragmentsStack(Bundle outState) {
        int[] stack = new int[fragmentsStack.size()];
        for (int i = 0; i < stack.length; i++) {
            stack[i] = fragmentsStack.get(i);
        }
        outState.putIntArray(FRAGMENTS_STACK_KEY, stack);
    }
    private void restoreFragmentsStack(Bundle savedInstanceState) {
        try {
            int[] stack = savedInstanceState.getIntArray(FRAGMENTS_STACK_KEY);
            if (stack != null) {
                for (int fragmentId : stack) {
                    fragmentsStack.push(fragmentId);
                }
            }
        } catch (Exception ignored) {
        }
    }
    private void updateHeader(Fragment fragment) {
        try {
            android.widget.TextView titleView = findView(R.id.toolbar_title);
            if (fragment instanceof MainFragment) {
                View header = ((MainFragment) fragment).getHeader(this);
                if (header != null) setToolbarView(header);
            }
            if (titleView != null) {
                if (fragment == search) titleView.setText(R.string.search);
                else if (fragment == transfers) titleView.setText(R.string.transfers);
                else if (fragment == servers) titleView.setText(R.string.servers);
            }
        } catch (Throwable e) {
            log.error("Error updating main header", e);
        }
    }
    private void switchContent(Fragment fragment, boolean addToStack) {
        hideFragments(getFragmentManager().beginTransaction()).show(fragment).commitAllowingStateLoss();
        if (addToStack && (fragmentsStack.isEmpty() || fragmentsStack.peek() != fragment.getId())) {
            fragmentsStack.push(fragment.getId());
        }
        currentFragment = fragment;
        updateHeader(fragment);
        if (currentFragment instanceof MainFragment) {
            ((MainFragment) currentFragment).onShow();
        }
    }
    public Fragment getFragmentByMenuId(int id) {
        if (id == R.id.menu_main_servers) return servers;
        else if (id == R.id.menu_main_search) return search;
        else if (id == R.id.menu_main_transfers) return transfers;
        return null;
    }
    public void switchContent(Fragment fragment) {
        switchContent(fragment, true);
    }
    public Fragment getCurrentFragment() {
        return currentFragment;
    }
    public SearchFragment getSearchFragment() {
        return search;
    }
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item == null) return false;
        return super.onOptionsItemSelected(item);
    }
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }
    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
    }
    public void syncNavigationMenu() {
        invalidateOptionsMenu();
        if (bottomNav != null) {
            int menuId = getNavMenuIdByFragment(getCurrentFragment());
            if (menuId != -1) {
                bottomNav.setSelectedItemId(menuId);
            }
        }
    }
    private void setupActionBar() {
        // Toolbar is configured entirely via XML layout and colors.xml
    }
    private void setupBottomNav() {
        bottomNav = findView(R.id.bottom_navigation);
        if (bottomNav == null) return;
        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_main_search)    { switchContent(search);    return true; }
            if (id == R.id.menu_main_transfers) { switchContent(transfers); return true; }
            if (id == R.id.menu_main_servers)   { switchContent(servers);   return true; }
            if (id == R.id.menu_main_shutdown)  { showShutdownDialog();     return true; }
            return false;
        });
    }

    private void setupConnectSwitch() {
        connectSwitch = findView(R.id.toolbar_connect_switch);
        if (connectSwitch == null) return;
        syncConnectSwitch();
        connectSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return; // ignore programmatic changes
            if (isChecked && Engine.instance().isStopped()) {
                connectSwitch.setEnabled(false);
                new AsyncTask<Void, Void, Void>() {
                    @Override protected Void doInBackground(Void... v) {
                        Engine.instance().startServices(); return null;
                    }
                    @Override protected void onPostExecute(Void r) { syncConnectSwitch(); }
                }.execute();
            } else if (!isChecked && Engine.instance().isStarted()) {
                connectSwitch.setEnabled(false);
                new AsyncTask<Void, Void, Void>() {
                    @Override protected Void doInBackground(Void... v) {
                        Engine.instance().stopServices(true); return null;
                    }
                    @Override protected void onPostExecute(Void r) { syncConnectSwitch(); }
                }.execute();
            }
        });
    }

    public void syncConnectSwitch() {
        if (connectSwitch == null) return;
        connectSwitch.setEnabled(true);
        connectSwitch.setChecked(Engine.instance().isStarted());
    }

    @Override
    public void onServiceConnected(final ComponentName name, final IBinder service) {
    }
    @Override
    public void onServiceDisconnected(final ComponentName name) {
    }
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        DangerousPermissionsChecker checker = permissionsCheckers.get(requestCode);
        if (checker != null) {
            checker.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }
    @Override
    public void onClick(DialogInterface dialogInterface, int i) {
        if (lastLoadedServers != null) {
            ConfigurationManager.instance().setSerializable(Constants.PREF_KEY_SERVERS_LIST, lastLoadedServers);
            servers.setupAdapter();
            controller.showServers();
            lastLoadedServers = null;
        }
    }
    public Fragment getFragmentByNavMenuId(int id) {
        if (id == R.id.menu_main_search) return search;
        else if (id == R.id.menu_main_servers) return servers;
        else if (id == R.id.menu_main_transfers) return transfers;
        return null;
    }
    private int getNavMenuIdByFragment(Fragment fragment) {
        if (fragment == search) return R.id.menu_main_search;
        else if (fragment == servers) return R.id.menu_main_servers;
        else if (fragment == transfers) return R.id.menu_main_transfers;
        return -1;
    }
}
