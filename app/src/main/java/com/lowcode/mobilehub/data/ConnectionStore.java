package com.lowcode.mobilehub.data;

import android.content.SharedPreferences;
import android.text.TextUtils;

import com.lowcode.mobilehub.App;
import com.lowcode.mobilehub.model.Connection;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 连接列表的持久化。数据量很小，直接存成一段 JSON 放进 SharedPreferences。
 */
public final class ConnectionStore {

    private static final String KEY_LIST = "connections_v2";
    private static final String KEY_CURRENT = "current_connection_id";

    private ConnectionStore() {
    }

    private static SharedPreferences sp() {
        return App.sp();
    }

    public static List<Connection> all() {
        List<Connection> list = new ArrayList<>();
        String raw = sp().getString(KEY_LIST, "");
        if (TextUtils.isEmpty(raw)) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                list.add(Connection.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {
        }
        Collections.sort(list, (a, b) -> Long.compare(b.lastUsedAt, a.lastUsedAt));
        return list;
    }

    public static void saveAll(List<Connection> list) {
        JSONArray arr = new JSONArray();
        for (Connection c : list) {
            arr.put(c.toJson());
        }
        sp().edit().putString(KEY_LIST, arr.toString()).apply();
    }

    public static Connection get(String id) {
        if (id == null) return null;
        for (Connection c : all()) {
            if (id.equals(c.id)) return c;
        }
        return null;
    }

    /** 新增或按 id 更新。 */
    public static void upsert(Connection conn) {
        List<Connection> list = all();
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(conn.id)) {
                list.set(i, conn);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(conn);
        }
        saveAll(list);
    }

    public static void remove(String id) {
        List<Connection> list = all();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
        saveAll(list);
        if (id.equals(currentId())) {
            sp().edit().remove(KEY_CURRENT).apply();
        }
    }

    public static boolean exists(String url) {
        for (Connection c : all()) {
            if (c.url.equalsIgnoreCase(url)) return true;
        }
        return false;
    }

    public static String currentId() {
        return sp().getString(KEY_CURRENT, "");
    }

    public static void setCurrentId(String id) {
        sp().edit().putString(KEY_CURRENT, id == null ? "" : id).apply();
    }

    public static int count() {
        return all().size();
    }
}