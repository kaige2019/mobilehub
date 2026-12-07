package com.lowcode.mobilehub.model;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * 一个已添加的系统连接。
 */
public class Connection {

    public String id;
    public String name;
    public String url;
    public long lastUsedAt;
    /** 最近一次探测结果：0 未知，1 在线，2 离线 */
    public int status = 0;

    public Connection() {
        this.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public Connection(String name, String url) {
        this();
        this.name = name;
        this.url = url;
    }

    public static Connection fromJson(JSONObject o) {
        Connection c = new Connection();
        c.id = o.optString("id", c.id);
        c.name = o.optString("name", "");
        c.url = o.optString("url", "");
        c.lastUsedAt = o.optLong("lastUsedAt", 0);
        c.status = o.optInt("status", 0);
        return c;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("name", name);
            o.put("url", url);
            o.put("lastUsedAt", lastUsedAt);
            o.put("status", status);
        } catch (JSONException ignored) {
        }
        return o;
    }

    public String host() {
        try {
            java.net.URI u = java.net.URI.create(url);
            String h = u.getHost();
            if (h == null) return url;
            int p = u.getPort();
            return p > 0 ? h + ":" + p : h;
        } catch (Exception e) {
            return url;
        }
    }

    /** 取名称首字作为列表图标文字，中文取第一个字，英文取首字母大写。 */
    public String initial() {
        if (name == null || name.trim().isEmpty()) return "?";
        String n = name.trim();
        return n.substring(0, 1).toUpperCase();
    }
}