package io.github.daqinshihuang.sesame.util;

import java.io.IOException;
import java.net.URLDecoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 极简 WebDAV 客户端：只覆盖云备份需要的 MKCOL / PUT / PROPFIND / DELETE。
 * <p>坚果云、AList、自建 WebDAV 都按 RFC 4918 实现，这些方法足够。
 * 认证走 HTTP Basic（坚果云要求使用「应用密码」）。
 */
public final class WebDavClient {

    private static final String TAG = "WebDav";

    private static final MediaType XML = MediaType.parse("application/xml; charset=utf-8");
    private static final MediaType OCTET = MediaType.parse("application/octet-stream");

    /** PROPFIND 取文件名、修改时间与大小，Depth:1 列出直接子项 */
    private static final String PROPFIND_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                    + "<d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:displayname/><d:getlastmodified/><d:getcontentlength/><d:resourcetype/>"
                    + "</d:prop></d:propfind>";

    /** 命名空间前缀在不同服务端写法不一（d:href / D:href / href） */
    private static final Pattern HREF_PATTERN =
            Pattern.compile("(?i)<[a-z0-9]*:?href>([^<]+)</[a-z0-9]*:?href>");
    private static final Pattern RESPONSE_PATTERN =
            Pattern.compile("(?is)<[a-z0-9]*:?response[^>]*>(.*?)</[a-z0-9]*:?response>");
    private static final Pattern LAST_MODIFIED_PATTERN =
            Pattern.compile("(?is)<[a-z0-9]*:?getlastmodified[^>]*>([^<]+)<");
    private static final Pattern CONTENT_LENGTH_PATTERN =
            Pattern.compile("(?is)<[a-z0-9]*:?getcontentlength[^>]*>([^<]+)<");
    private static final Pattern COLLECTION_PATTERN =
            Pattern.compile("(?is)<[a-z0-9]*:?collection\\b");
    /** 下载备份包的硬上限：配置类备份通常只有几百 KB，超过 64MB 多半不是正常备份包 */
    private static final long MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024;

    /** 远端目录中的一项（文件或子目录的元数据） */
    public static final class Entry {
        public final String name;
        public final long size;
        public final long lastModified;

        Entry(String name, long size, long lastModified) {
            this.name = name;
            this.size = size;
            this.lastModified = lastModified;
        }
    }

    private final HttpUrl baseUrl;
    private final String authorization;
    private final OkHttpClient client;

    public WebDavClient(String url, String username, String password) throws IOException {
        String normalized = url == null ? "" : url.trim();
        if (!normalized.endsWith("/")) {
            normalized = normalized + "/";
        }
        HttpUrl parsed = HttpUrl.parse(normalized);
        if (parsed == null) {
            throw new IOException("WebDAV 地址格式不正确");
        }
        this.baseUrl = parsed;
        this.authorization = (username == null || username.isEmpty())
                ? null : Credentials.basic(username, password == null ? "" : password);
        this.client = HttpClientProvider.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .build();
    }

    /** 连接与鉴权是否可用：对根目录发一次 Depth:0 的 PROPFIND */
    public void verify() throws IOException {
        Request request = new Request.Builder()
                .url(baseUrl)
                .method("PROPFIND", RequestBody.create(PROPFIND_BODY, XML))
                .header("Depth", "0")
                .header("Authorization", authorizationOrEmpty())
                .build();
        try (Response response = client.newCall(request).execute()) {
            checkAuth(response);
            if (!response.isSuccessful() && response.code() != 207) {
                throw new IOException("服务器返回 " + response.code());
            }
        }
    }

    /** 逐级创建目录；已存在（405）视为成功 */
    public void ensureDirectory(String relativeDir) throws IOException {
        String path = trimSlashes(relativeDir);
        if (path.isEmpty()) {
            return;
        }
        StringBuilder current = new StringBuilder();
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            if (current.length() > 0) {
                current.append('/');
            }
            current.append(segment);
            mkcol(current.toString());
        }
    }

    private void mkcol(String relative) throws IOException {
        Request request = new Request.Builder()
                .url(urlFor(relative))
                .method("MKCOL", RequestBody.create(new byte[0], null))
                .header("Authorization", authorizationOrEmpty())
                .build();
        try (Response response = client.newCall(request).execute()) {
            checkAuth(response);
            int code = response.code();
            // 201 新建成功；405 已存在；301/302 部分服务端会重定向到带斜杠的目录
            if (code == 201 || code == 204 || code == 200 || code == 301 || code == 302) {
                return;
            }
            if (code == 405) {
                return;
            }
            throw new IOException("创建目录失败：" + code);
        }
    }

    /** 上传文件（覆盖同名文件） */
    public void put(String relativePath, byte[] data) throws IOException {
        Request request = new Request.Builder()
                .url(urlFor(relativePath))
                .put(RequestBody.create(data, OCTET))
                .header("Authorization", authorizationOrEmpty())
                .build();
        try (Response response = client.newCall(request).execute()) {
            checkAuth(response);
            if (!response.isSuccessful()) {
                throw new IOException("上传失败：" + response.code());
            }
        }
    }

    /** 下载文件内容 */
    public byte[] get(String relativePath) throws IOException {
        Request request = new Request.Builder()
                .url(urlFor(relativePath))
                .get()
                .header("Authorization", authorizationOrEmpty())
                .build();
        try (Response response = client.newCall(request).execute()) {
            checkAuth(response);
            if (!response.isSuccessful()) {
                throw new IOException("下载失败：" + response.code());
            }
            if (response.body() == null) {
                return new byte[0];
            }
            long length = response.body().contentLength();
            if (length > MAX_DOWNLOAD_BYTES) {
                throw new IOException("备份文件过大：" + length + " 字节");
            }
            byte[] data = response.body().bytes();
            if (data.length > MAX_DOWNLOAD_BYTES) {
                throw new IOException("备份文件过大：" + data.length + " 字节");
            }
            return data;
        }
    }

    /**
     * 列出目录下的文件（不含子目录），尽量附带大小与修改时间。
     * <p>服务端不可用或解析失败时返回空表：调用方据此提示列表为空，不抛异常。
     */
    public List<Entry> listEntries(String relativeDir) {
        Map<String, Entry> result = new LinkedHashMap<>();
        Request request = new Request.Builder()
                .url(urlFor(relativeDir))
                .method("PROPFIND", RequestBody.create(PROPFIND_BODY, XML))
                .header("Depth", "1")
                .header("Authorization", authorizationOrEmpty())
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() && response.code() != 207) {
                return new ArrayList<>();
            }
            String body = response.body() == null ? "" : response.body().string();
            Matcher responseMatcher = RESPONSE_PATTERN.matcher(body);
            while (responseMatcher.find()) {
                String block = responseMatcher.group(1);
                if (block == null || COLLECTION_PATTERN.matcher(block).find()) {
                    continue;
                }
                Matcher hrefMatcher = HREF_PATTERN.matcher(block);
                if (!hrefMatcher.find()) {
                    continue;
                }
                String name = parseName(hrefMatcher.group(1));
                if (name.isEmpty()) {
                    continue;
                }
                long size = 0L;
                Matcher lengthMatcher = CONTENT_LENGTH_PATTERN.matcher(block);
                if (lengthMatcher.find()) {
                    try {
                        size = Long.parseLong(lengthMatcher.group(1).trim());
                    } catch (Throwable ignored) {
                        size = 0L;
                    }
                }
                long modified = 0L;
                Matcher modifiedMatcher = LAST_MODIFIED_PATTERN.matcher(block);
                if (modifiedMatcher.find()) {
                    modified = parseHttpDate(modifiedMatcher.group(1).trim());
                }
                result.put(name, new Entry(name, size, modified));
            }
            if (result.isEmpty()) {
                // 部分服务端不返回标准 response 块，退回只解析 href
                Matcher matcher = HREF_PATTERN.matcher(body);
                while (matcher.find()) {
                    String name = parseName(matcher.group(1));
                    if (!name.isEmpty()) {
                        result.put(name, new Entry(name, 0L, 0L));
                    }
                }
            }
        } catch (Throwable t) {
            Log.debug(TAG + " 列出目录失败: " + t);
        }
        return new ArrayList<>(result.values());
    }

    /**
     * 列出目录下的文件名（不含子目录）。
     * <p>服务端不可用或解析失败时返回空表：调用方只用它做清理，不能因此让备份失败。
     */
    public List<String> listFiles(String relativeDir) {
        List<String> names = new ArrayList<>();
        for (Entry entry : listEntries(relativeDir)) {
            names.add(entry.name);
        }
        return names;
    }

    private static String parseName(String href) {
        String value = href == null ? "" : href;
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        int slash = value.lastIndexOf('/');
        String name = slash >= 0 ? value.substring(slash + 1) : value;
        if (name.isEmpty()) {
            return "";
        }
        try {
            return URLDecoder.decode(name, "UTF-8");
        } catch (Throwable ignored) {
            return name;
        }
    }

    private static long parseHttpDate(String value) {
        if (value == null || value.isEmpty()) {
            return 0L;
        }
        String[] patterns = new String[]{
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
        };
        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("GMT"));
                Date date = format.parse(value);
                if (date != null) {
                    return date.getTime();
                }
            } catch (Throwable ignored) {
                // 尝试下一个格式
            }
        }
        return 0L;
    }

    /** 删除文件；失败由调用方忽略 */
    public void delete(String relativePath) throws IOException {
        Request request = new Request.Builder()
                .url(urlFor(relativePath))
                .delete()
                .header("Authorization", authorizationOrEmpty())
                .build();
        try (Response response = client.newCall(request).execute()) {
            checkAuth(response);
            int code = response.code();
            if (!response.isSuccessful() && code != 404) {
                throw new IOException("删除失败：" + code);
            }
        }
    }

    private HttpUrl urlFor(String relative) {
        HttpUrl.Builder builder = baseUrl.newBuilder();
        for (String segment : trimSlashes(relative).split("/")) {
            if (!segment.isEmpty()) {
                builder.addPathSegment(segment);
            }
        }
        return builder.build();
    }

    private String authorizationOrEmpty() {
        return authorization == null ? "" : authorization;
    }

    private static void checkAuth(Response response) throws IOException {
        if (response.code() == 401 || response.code() == 403) {
            throw new IOException("认证失败（" + response.code() + "），请检查用户名与应用密码");
        }
    }

    private static String trimSlashes(String value) {
        if (value == null) {
            return "";
        }
        String path = value.trim();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    /** 供清理逻辑排序使用：按文件名倒序（时间戳前缀天然可比） */
    public static List<String> newestFirst(List<String> names) {
        List<String> copy = new ArrayList<>(names);
        Collections.sort(copy, Collections.reverseOrder());
        return copy;
    }
}
