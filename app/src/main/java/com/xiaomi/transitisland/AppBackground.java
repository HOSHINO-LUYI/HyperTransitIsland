package com.xiaomi.transitisland;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 全局自定义壁纸背景。
 *
 * 图片复制到应用私有目录，避免 SAF Uri 权限失效；显示时使用 CENTER_CROP
 * 等比缩放并裁掉超出部分，不拉伸原图。没有自定义图时恢复默认渐变。
 */
public final class AppBackground {

    private static final String FILE_NAME = "custom_bg";
    private static final String TAG = "app_custom_bg";

    private static Bitmap sBitmap;
    private static String sBitmapKey;

    private AppBackground() {
    }

    public static File file(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    public static boolean exists(Context context) {
        File f = file(context);
        return f.exists() && f.length() > 0;
    }

    public static void apply(Activity activity) {
        if (activity == null) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) return;
        ViewGroup page = (ViewGroup) content.getChildAt(0);
        apply(activity, page);
    }

    /** 供 GlassFx 在统一遍历页面时调用，保证壁纸位于氛围层和卡片之下。 */
    public static void apply(Context context, ViewGroup page) {
        if (context == null || page == null) return;
        ImageView bg = page.findViewWithTag(TAG) instanceof ImageView
                ? (ImageView) page.findViewWithTag(TAG) : null;
        File file = file(context);

        if (!exists(context)) {
            if (bg != null) page.removeView(bg);
            page.setBackgroundResource(R.drawable.bg_gradient);
            return;
        }

        if (bg == null) {
            bg = new ImageView(context);
            bg.setTag(TAG);
            bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bg.setAdjustViewBounds(false);
            bg.setClickable(false);
            bg.setFocusable(false);
            bg.setImportantForAccessibility(ViewGroup.IMPORTANT_FOR_ACCESSIBILITY_NO);
            page.addView(bg, 0, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }

        Bitmap bitmap = loadBitmap(context, file);
        if (bitmap != null) bg.setImageBitmap(bitmap);
        // 壁纸自身铺满，避免默认渐变在图片解码前/边缘处透出。
        page.setBackground(null);
    }

    public static boolean importUri(Context context, Uri uri) {
        if (context == null || uri == null) return false;
        File target = file(context);
        File tmp = new File(context.getFilesDir(), FILE_NAME + ".tmp");
        InputStream in = null;
        OutputStream out = null;
        try {
            in = context.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            out = new FileOutputStream(tmp);
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            out.flush();
            closeQuietly(in);
            closeQuietly(out);
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                // 个别机型 rename 失败时退回复制。
                copyFile(tmp, target);
                tmp.delete();
            }
            clearCache();
            return true;
        } catch (Throwable t) {
            AppLog.e("AppBackground.importUri: " + t);
            closeQuietly(in);
            closeQuietly(out);
            if (tmp.exists()) tmp.delete();
            return false;
        }
    }

    public static void clear(Context context) {
        try {
            File f = file(context);
            if (f.exists()) f.delete();
            clearCache();
        } catch (Throwable t) {
            AppLog.e("AppBackground.clear: " + t);
        }
    }

    private static void clearCache() {
        sBitmap = null;
        sBitmapKey = null;
    }

    private static Bitmap loadBitmap(Context context, File file) {
        String key = file.getAbsolutePath() + ":" + file.lastModified() + ":" + file.length();
        if (sBitmap != null && key.equals(sBitmapKey) && !sBitmap.isRecycled()) {
            return sBitmap;
        }
        try {
            android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int reqW = Math.max(dm.widthPixels, dm.heightPixels);
            int reqH = reqW;

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            int halfW = bounds.outWidth / 2;
            int halfH = bounds.outHeight / 2;
            while ((halfW / sample) >= reqW && (halfH / sample) >= reqH) sample *= 2;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            bitmap = applyExifRotation(file, bitmap);
            sBitmap = bitmap;
            sBitmapKey = key;
            return bitmap;
        } catch (Throwable t) {
            AppLog.e("AppBackground.loadBitmap: " + t);
            return null;
        }
    }

    private static Bitmap applyExifRotation(File file, Bitmap bitmap) {
        if (bitmap == null) return null;
        try {
            android.media.ExifInterface exif =
                    new android.media.ExifInterface(file.getAbsolutePath());
            int orientation = exif.getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            int degrees = 0;
            if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
            else if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
            else if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;
            if (degrees == 0) return bitmap;

            Matrix m = new Matrix();
            m.postRotate(degrees);
            Bitmap rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), m, true);
            if (rotated != bitmap) bitmap.recycle();
            return rotated;
        } catch (Throwable ignored) {
            return bitmap;
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        InputStream in = new java.io.FileInputStream(src);
        OutputStream out = new FileOutputStream(dst);
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        out.flush();
        in.close();
        out.close();
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }
}
