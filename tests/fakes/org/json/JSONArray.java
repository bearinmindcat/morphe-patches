package org.json;
import java.util.*;
public class JSONArray {
    final ArrayList<Object> list = new ArrayList<>();
    public JSONArray() {}
    public JSONArray(String s) throws JSONException { Object o = new JSONObject.P(s).value(); if (!(o instanceof JSONArray)) throw new JSONException("not an array"); list.addAll(((JSONArray) o).list); }
    public int length() { return list.size(); }
    public Object opt(int i) { return i < list.size() ? list.get(i) : null; }
    public JSONObject optJSONObject(int i) { Object o = opt(i); return o instanceof JSONObject ? (JSONObject) o : null; }
    public JSONArray getJSONArray(int i) throws JSONException { Object o = opt(i); if (o instanceof JSONArray) return (JSONArray) o; throw new JSONException("no array at " + i); }
    public JSONObject getJSONObject(int i) throws JSONException { Object o = opt(i); if (o instanceof JSONObject) return (JSONObject) o; throw new JSONException("no object"); }
    public String getString(int i) throws JSONException { Object o = opt(i); if (o == null) throw new JSONException("none"); return String.valueOf(o); }
    public long getLong(int i) throws JSONException { Double v = JSONObject.num(opt(i)); if (v == null) throw new JSONException("nan"); return v.longValue(); }
    public double getDouble(int i) throws JSONException { Double v = JSONObject.num(opt(i)); if (v == null) throw new JSONException("nan"); return v; }
    public int optInt(int i) { return optInt(i, 0); }
    public int optInt(int i, int d) { Double v = JSONObject.num(opt(i)); return v == null ? d : v.intValue(); }
    public long optLong(int i) { return optLong(i, 0); }
    public long optLong(int i, long d) { Double v = JSONObject.num(opt(i)); return v == null ? d : v.longValue(); }
    public double optDouble(int i, double d) { Double v = JSONObject.num(opt(i)); return v == null ? d : v; }
    public String optString(int i, String d) { Object o = opt(i); return o == null ? d : String.valueOf(o); }
    public JSONArray put(Object v) { list.add(v); return this; }
    public JSONArray put(long v) { list.add(v); return this; }
    public JSONArray put(int v) { list.add((long) v); return this; }
    public JSONArray put(double v) { list.add(v); return this; }
    public JSONArray put(boolean v) { list.add(v); return this; }
    static String q(String s) { StringBuilder b = new StringBuilder("\""); for (char c : s.toCharArray()) { if (c == '"' || c == '\\') b.append('\\').append(c); else if (c == '\n') b.append("\\n"); else b.append(c); } return b.append('"').toString(); }
    static String w(Object o) { if (o instanceof String) return q((String) o); return String.valueOf(o); }
    public String toString() { StringBuilder b = new StringBuilder("["); for (int i = 0; i < list.size(); i++) { if (i > 0) b.append(','); b.append(w(list.get(i))); } return b.append(']').toString(); }
}
