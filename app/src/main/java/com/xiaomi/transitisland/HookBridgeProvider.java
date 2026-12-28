package com.xiaomi.transitisland;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * v1.1.0：联动模式 IPC 桥。
 * 高德/百度进程（LSPosed 模块）经 ContentProvider.call 把行程快照 JSON 发回主 App；
 * 小爱进程仅回传码号上岛取证 RAW。调用方限定为高德/百度/小爱，防止第三方伪造数据。
 */
public class HookBridgeProvider extends ContentProvider {

    public static final String AUTHORITY = "com.xiaomi.transitisland.hookbridge";
    private static final String CALLER_AMAP = "com.autonavi.minimap";
    private static final String CALLER_BAIDU = "com.baidu.BaiduMap";
    private static final String CALLER_VOICE = "com.miui.voiceassist";
    private static final String CALLER_PA = "com.miui.personalassistant";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        try {
            String caller = getCallingPackage();
            if (!CALLER_AMAP.equals(caller) && !CALLER_BAIDU.equals(caller)
                    && !CALLER_VOICE.equals(caller) && !CALLER_PA.equals(caller)) {
                AppLog.w("HookBridge: 拒绝非地图/小爱/智能助理调用方 " + caller);
                return null;
            }
            if ("trip".equals(method) && arg != null) {
                LinkedTripAdapter.onTrip(getContext(), arg);
            } else if ("end".equals(method)) {
                LinkedTripAdapter.onEnd(getContext());
            } else if ("memory".equals(method) && arg != null) {
                MemorySceneAdapter.onMemory(getContext(), arg);
            } else if ("memory_clear".equals(method) && arg != null) {
                String snapshot = extras == null ? null : extras.getString("snapshot");
                MemorySceneAdapter.onMemoryClear(getContext(), arg, snapshot);
            } else if ("sa_train".equals(method) && arg != null) {
                TrainEvidenceAdapter.onTrain(getContext(), arg);
            } else if ("sa_event".equals(method) && arg != null) {
                TrainEvidenceAdapter.onEvent(getContext(), arg);
            }
        } catch (Throwable t) {
            AppLog.e("HookBridgeProvider.call: " + t);
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
