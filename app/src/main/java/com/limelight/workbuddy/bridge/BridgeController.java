package com.limelight.workbuddy.bridge;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.util.concurrent.atomic.AtomicReference;

import com.limelight.workbuddy.bridge.domain.BridgeEndpointSnapshot;
import com.limelight.workbuddy.bridge.domain.GestureConfig;
import com.limelight.workbuddy.bridge.shizuku.BridgeBinderProtocolV2;

import rikka.shizuku.Shizuku;

public final class BridgeController {
    private static final String TAG = "WorkBuddyAltTab";
    private static final int PERMISSION_REQUEST = 5742;
    private static volatile boolean initialized;
    private static volatile boolean binding;
    private static volatile boolean connected;
    private static volatile IBinder bridgeBinder;
    private static final AtomicReference<GestureConfig> DESIRED_GESTURE_CONFIG =
            new AtomicReference<>(GestureConfig.defaults());

    private static volatile String appPackageName;

    private static Shizuku.UserServiceArgs userServiceArgs() {
        return new Shizuku.UserServiceArgs(new ComponentName(
                appPackageName, BridgeUserService.class.getName()))
                .daemon(true)
                .processNameSuffix("bridge")
                .debuggable(false)
                .version(13);
    }

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            bridgeBinder = service;
            binding = false;
            connected = true;
            Log.i(TAG, "Shizuku user service connected");
            sendGestureConfig(service, DESIRED_GESTURE_CONFIG.get());
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bridgeBinder = null;
            binding = false;
            connected = false;
            Log.w(TAG, "Shizuku user service disconnected");
        }
    };

    private BridgeController() {
    }

    public static synchronized void initialize(Context context, GestureConfig initialConfig) {
        appPackageName = context.getPackageName();
        DESIRED_GESTURE_CONFIG.set(initialConfig);
        if (initialized) {
            IBinder binder = bridgeBinder;
            if (connected && binder != null && binder.isBinderAlive()) {
                sendGestureConfig(binder, initialConfig);
            }
            return;
        }
        initialized = true;
        Shizuku.addBinderReceivedListenerSticky(BridgeController::startIfAuthorized);
        Shizuku.addBinderDeadListener(() -> {
            bridgeBinder = null;
            binding = false;
            connected = false;
        });
        Shizuku.addRequestPermissionResultListener((requestCode, grantResult) -> {
            if (requestCode == PERMISSION_REQUEST
                    && grantResult == PackageManager.PERMISSION_GRANTED) {
                startBridge();
            }
        });
        startIfAuthorized();
    }

    public static void requestPermissionOrStart() {
        if (!Shizuku.pingBinder()) {
            Log.w(TAG, "Shizuku is not running");
            return;
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            startBridge();
        } else if (!Shizuku.shouldShowRequestPermissionRationale()) {
            Shizuku.requestPermission(PERMISSION_REQUEST);
        }
    }

    public static void startIfAuthorized() {
        try {
            if (Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                startBridge();
            }
        } catch (Throwable error) {
            Log.w(TAG, "Cannot start bridge yet", error);
        }
    }

    private static synchronized void startBridge() {
        if (binding || connected) {
            return;
        }
        binding = true;
        try {
            Shizuku.bindUserService(userServiceArgs(), CONNECTION);
        } catch (Throwable error) {
            binding = false;
            Log.e(TAG, "Failed to bind Shizuku user service", error);
        }
    }

    public static String statusText() {
        if (!Shizuku.pingBinder()) {
            return "状态：Shizuku 未运行";
        }
        try {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return "状态：等待 Shizuku 授权";
            }
        } catch (Throwable error) {
            return "状态：正在连接 Shizuku";
        }
        if (connected) {
            return "状态：底层桥接已运行";
        }
        if (binding) {
            return "状态：正在启动底层桥接";
        }
        return "状态：已授权，等待启动";
    }

    public static BridgeEndpointSnapshot endpointSnapshot() {
        IBinder binder = bridgeBinder;
        if (!connected || binder == null || !binder.isBinderAlive()) {
            return BridgeEndpointSnapshot.offline("binder-offline");
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BridgeBinderProtocolV2.DESCRIPTOR);
            if (!binder.transact(BridgeBinderProtocolV2.TRANSACTION_STATUS, data, reply, 0)) {
                return BridgeEndpointSnapshot.unknown("transaction-failed");
            }
            reply.readException();
            BridgeBinderProtocolV2.Snapshot status = BridgeBinderProtocolV2.readStatus(reply);
            return status.ready
                    ? BridgeEndpointSnapshot.ready(status.version, status.protocol, status.ruleIds)
                    : BridgeEndpointSnapshot.unknown(status.errorCode);
        } catch (Throwable error) {
            Log.w(TAG, "Cannot read native bridge status", error);
            return BridgeEndpointSnapshot.unknown("binder-exception");
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    public static boolean setActive(boolean active) {
        IBinder binder = bridgeBinder;
        if (!connected || binder == null || !binder.isBinderAlive()) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BridgeBinderProtocolV2.DESCRIPTOR);
            data.writeInt(active ? 1 : 0);
            if (!binder.transact(BridgeBinderProtocolV2.TRANSACTION_SET_ACTIVE, data, reply, 0)) {
                return false;
            }
            reply.readException();
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "Cannot change native bridge state", error);
            return false;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    public static boolean setGestureConfig(GestureConfig config) {
        DESIRED_GESTURE_CONFIG.set(config);
        IBinder binder = bridgeBinder;
        if (!connected || binder == null || !binder.isBinderAlive()) {
            return false;
        }
        return sendGestureConfig(binder, config);
    }

    private static boolean sendGestureConfig(IBinder binder, GestureConfig config) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BridgeBinderProtocolV2.DESCRIPTOR);
            BridgeBinderProtocolV2.writeGestureConfig(data, config);
            if (!binder.transact(
                    BridgeBinderProtocolV2.TRANSACTION_SET_GESTURE_CONFIG,
                    data,
                    reply,
                    0)) {
                return false;
            }
            reply.readException();
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "Cannot change gesture configuration", error);
            return false;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }
}
