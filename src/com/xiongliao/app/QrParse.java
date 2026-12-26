package com.xiongliao.app;

/** Pure QR-text parsing for add-friend routing; headless-testable. */
public final class QrParse {
    public static final int UNKNOWN = 0, INVITE = 1, HANDLE = 2, GROUP = 3, CHANNEL = 4;

    public static final class Result {
        public final int kind;
        public final String value;
        Result(int k, String v) { kind = k; value = v; }
    }

    public static Result parse(String raw) {
        if (raw == null) return new Result(UNKNOWN, "");
        String t = raw.trim();
        if (t.isEmpty()) return new Result(UNKNOWN, "");
        // https://xl.xingqiba888.top/@handle , /join/CODE, /invite/CODE, /c/name
        int scheme = t.indexOf("://");
        if (scheme > 0) {
            String rest = t.substring(scheme + 3);
            int qq = rest.indexOf('?');
            if (qq >= 0 && rest.indexOf('/') < 0) {
                for (String kv : rest.substring(qq + 1).split("&")) {
                    if (kv.startsWith("code=")) return classifyCode(urlDecode(kv.substring(5)));
                }
            }
            int slash = rest.indexOf('/');
            String path = slash >= 0 ? rest.substring(slash + 1) : "";
            String query = "";
            int q = path.indexOf('?');
            if (q >= 0) { query = path.substring(q + 1); path = path.substring(0, q); }
            for (String kv : query.split("&")) {
                if (kv.startsWith("code=")) return classifyCode(urlDecode(kv.substring(5)));
            }
            if (path.startsWith("@") && path.length() > 1)
                return new Result(HANDLE, urlDecode(path.substring(1)));
            if (path.startsWith("join/")) return classifyCode(urlDecode(path.substring(5)));
            if (path.startsWith("invite/")) return classifyCode(urlDecode(path.substring(7)));
            if (path.startsWith("c/") && path.length() > 2)
                return new Result(CHANNEL, urlDecode(path.substring(2)));
            if (!path.isEmpty() && !path.contains("/"))
                return new Result(HANDLE, urlDecode(path));
            return new Result(UNKNOWN, t);
        }
        if (t.startsWith("@") && t.length() > 1 && t.length() <= 41)
            return new Result(HANDLE, t.substring(1));
        return classifyCode(t);
    }

    static Result classifyCode(String code) {
        if (code == null) return new Result(UNKNOWN, "");
        code = code.trim();
        if (code.startsWith("XL1.")) return new Result(INVITE, code);
        if (code.startsWith("XLGR1.")) return new Result(GROUP, code);
        if (code.startsWith("XLCH1.")) return new Result(CHANNEL, code);
        return new Result(UNKNOWN, code);
    }

    static String urlDecode(String s) {
        try { return java.net.URLDecoder.decode(s, "UTF-8"); }
        catch (Exception e) { return s; }
    }
}
