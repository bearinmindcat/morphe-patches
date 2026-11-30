package org.json;
import java.util.*;
public class JSONObject {
    public static final Object NULL = new Object() { public String toString() { return "null"; } };
    final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
    public JSONObject() {}
    public JSONObject(String s) throws JSONException { Object o = new P(s).value(); if (!(o instanceof JSONObject)) throw new JSONException("not an object"); map.putAll(((JSONObject) o).map); }
    public Object opt(String k) { return map.get(k); }
    public JSONArray optJSONArray(String k) { Object o = map.get(k); return o instanceof JSONArray ? (JSONArray) o : null; }
    public JSONObject optJSONObject(String k) { Object o = map.get(k); return o instanceof JSONObject ? (JSONObject) o : null; }
    public String optString(String k) { return optString(k, ""); }
    public String optString(String k, String d) { Object o = map.get(k); return o == null ? d : String.valueOf(o); }
    public int optInt(String k) { return optInt(k, 0); }
    public int optInt(String k, int d) { Double v = num(map.get(k)); return v == null ? d : v.intValue(); }
    public long optLong(String k, long d) { Double v = num(map.get(k)); return v == null ? d : v.longValue(); }
    public double optDouble(String k, double d) { Double v = num(map.get(k)); return v == null ? d : v; }
    static Double num(Object o) { if (o instanceof Number) return ((Number) o).doubleValue(); if (o instanceof String) { try { return Double.parseDouble(((String) o).trim()); } catch (NumberFormatException e) { return null; } } return null; }
    public JSONObject put(String k, Object v) { map.put(k, v); return this; }
    public String toString() { StringBuilder b = new StringBuilder("{"); boolean f = true; for (Map.Entry<String, Object> e : map.entrySet()) { if (!f) b.append(','); f = false; b.append(JSONArray.q(e.getKey())).append(':').append(JSONArray.w(e.getValue())); } return b.append('}').toString(); }
    static final class P {
        final String s; int i;
        P(String s) { this.s = s; }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        Object value() throws JSONException {
            ws(); char c = s.charAt(i);
            if (c == '{') { i++; JSONObject o = new JSONObject(); ws(); if (s.charAt(i) == '}') { i++; return o; } while (true) { ws(); String k = str(); ws(); i++; Object v = value(); o.map.put(k, v); ws(); char d = s.charAt(i++); if (d == '}') return o; } }
            if (c == '[') { i++; JSONArray a = new JSONArray(); ws(); if (s.charAt(i) == ']') { i++; return a; } while (true) { a.list.add(value()); ws(); char d = s.charAt(i++); if (d == ']') return a; } }
            if (c == '"') return str();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return NULL; }
            int st = i; while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String n = s.substring(st, i); if (n.isEmpty()) throw new JSONException("bad json at " + st);
            if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
            return Long.parseLong(n);
        }
        String str() throws JSONException {
            if (s.charAt(i) != '"') throw new JSONException("expected string at " + i); i++;
            StringBuilder b = new StringBuilder();
            while (true) { char c = s.charAt(i++); if (c == '"') return b.toString(); if (c == '\\') { char e = s.charAt(i++); switch (e) { case 'n': b.append('\n'); break; case 't': b.append('\t'); break; case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break; default: b.append(e); } } else b.append(c); }
        }
    }
}
