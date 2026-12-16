package io.github.xiaoaiswitch;

import android.content.Context;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import io.github.xiaoaiswitch.core.ModeProfiles;
import org.json.JSONObject;

/**
 * Screen-recognition "translate" actions in 8.2.81. The "翻译屏幕" tip keeps the original cloud
 * flow (it launches the system translation app); selection text/image translate bubbles are
 * rerouted through the configured model by sending a normal query through the main engine.
 */
final class ScreenRecognition {
    private static final String TRANSLATE_SERVICE = "com.xiaomi.voiceassistant.utils.o8";
    private static final String PRESENTER = "vr1.e0";
    private static final String OPERATION = "zq1.b";
    private static final String OPERATION_TYPE = "zq1.e";
    private static final String CONFIG_URI = "content://io.github.xiaoaiswitch.config";
    static final String IMAGE_PROMPT = "翻译这张图片中的文字";

    private ScreenRecognition() {}

    static void install(ClassLoader loader, AssistantVersion adapter) {
        String query = adapter.nativeQuery();
        String builder = adapter.nativeBuilder();
        if (query == null || builder == null) return;
        hookText(loader, query, builder);
        hookImage(loader, query, builder);
    }

    private static void hookText(ClassLoader loader, String query, String builder) {
        Class<?> service = XposedHelpers.findClassIfExists(TRANSLATE_SERVICE, loader);
        if (service == null) return;
        XposedHelpers.findAndHookMethod(service, "startAiVisionTranslateText", Context.class, String.class,
                String.class, String.class, String.class, String.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Context context = (Context) param.args[0];
                            String text = (String) param.args[1];
                            if (text == null || text.trim().isEmpty() || !routeEnabled(context, "chat")) return;
                            sendQuery(loader, query, builder, "翻译以下文字：\n" + text,
                                    "com.miui.voiceassist.query&&xiaoaiswitch_translate");
                            param.setResult(0);
                        } catch (Throwable error) {
                            XposedBridge.log("XiaoAiSwitch: translate text " + error.getClass().getSimpleName());
                        }
                    }
                });
    }

    private static void hookImage(ClassLoader loader, String query, String builder) {
        Class<?> presenter = XposedHelpers.findClassIfExists(PRESENTER, loader);
        if (presenter == null) return;
        XposedHelpers.findAndHookMethod(presenter, "launchTranslateFromRecognition", RectF.class, String.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Object target = param.thisObject;
                            Context context = (Context) XposedHelpers.callMethod(target, "getActivity");
                            if (context == null || !routeEnabled(context, "vision")) return;
                            Object operation = XposedHelpers.newInstance(XposedHelpers.findClass(OPERATION, loader),
                                    XposedHelpers.getStaticObjectField(XposedHelpers.findClass(OPERATION_TYPE, loader), "CONTENT_NLP"),
                                    "OTHER", IMAGE_PROMPT);
                            XposedHelpers.callMethod(target, "takePictureAndSend", param.args[0], operation);
                            param.setResult(null);
                        } catch (Throwable error) {
                            XposedBridge.log("XiaoAiSwitch: translate image " + error.getClass().getSimpleName());
                        }
                    }
                });
    }

    /** Sends a normal main-engine query so the existing request hook can route it to the configured model. */
    private static void sendQuery(ClassLoader loader, String queryClass, String builderClass, String text, String origin) {
        Class<?> query = XposedHelpers.findClass(queryClass, loader);
        Class<?> builder = XposedHelpers.findClass(builderClass, loader);
        Object value = XposedHelpers.newInstance(builder);
        XposedHelpers.callMethod(value, "setQuery", text);
        XposedHelpers.callMethod(value, "setQueryOrigin", origin);
        int index = builderClass.lastIndexOf('$');
        if (index > 0) {
            try {
                Class<?> route = XposedHelpers.findClass(builderClass.substring(0, index) + "$a", loader);
                XposedHelpers.callMethod(value, "setEngineRouteMode", XposedHelpers.getStaticObjectField(route, "FORCE_MAIN"));
            } catch (Throwable ignored) {
                // The default route also reaches the main engine.
            }
        }
        XposedHelpers.callStaticMethod(query, "startQuery", XposedHelpers.callMethod(value, "build"));
    }

    private static boolean routeEnabled(Context context, String route) {
        try {
            Bundle result = context.getContentResolver().call(Uri.parse(CONFIG_URI), "config", null, null);
            String json = result == null ? null : result.getString("json");
            if (json == null) return false;
            JSONObject config = new JSONObject(json);
            return config.optBoolean("enabled", false) && ModeProfiles.resolve(config, route, false).enabled();
        } catch (Throwable error) {
            return false;
        }
    }
}
