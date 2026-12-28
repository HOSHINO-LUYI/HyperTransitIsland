package com.xiaomi.transitisland.watch;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

/**
 * 独立互联入口 Provider。
 *
 * 只做一件事：进程启动时把 WatchBridge 初始化起来。
 * 不读写任何数据、不导出、不注册权限，最大限度降低对宿主 App 的影响。
 * 因为它是 ContentProvider，系统会在 Application 创建后立刻实例化它，
 * 从而保证 SharedPreferences 变更监听与穿戴 SDK 回调能尽早生效。
 */
public class WatchProvider extends ContentProvider {

    private static final String TAG = "TransitWatch";

    @Override
    public boolean onCreate() {
        try {
            Context ctx = getContext();
            WatchBridge.init(ctx);
        } catch (Throwable t) {
            Log.e(TAG, "provider onCreate failed", t);
        }
        return true;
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
