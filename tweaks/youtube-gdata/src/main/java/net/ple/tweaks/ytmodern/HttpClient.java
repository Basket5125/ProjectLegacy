/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

final class HttpClient {
    private HttpClient() {
    }

    private static UpstreamClient client() throws IOException {
        UpstreamClient upstreamClient = Host.upstream;
        if (upstreamClient == null) {
            throw new IOException("upstream client not available");
        }
        return upstreamClient;
    }

    static String postJson(String str, String str2, String str3) throws IOException {
        return postJson(str, str2, str3, null);
    }

    static String postJson(String str, String str2, String str3, Map map) throws IOException {
        return postJson(str, str2, str3, map, 10000, 15000);
    }

    public static String postJson(String str, String str2, String str3, Map map, int i, int i2) throws IOException {
        UpstreamRequest header = UpstreamRequest.post(str, "application/json; charset=UTF-8", str2.getBytes("UTF-8")).header("Accept", "application/json");
        addHeaders(header, str3, map);
        return text(header, str);
    }

    static String getUrl(String str, String str2) throws IOException {
        return getUrl(str, str2, 10000, 15000);
    }

    public static String getUrl(String str, String str2, int i, int i2) throws IOException {
        UpstreamRequest upstreamRequest = UpstreamRequest.get(str);
        addHeaders(upstreamRequest, str2, null);
        return text(upstreamRequest, str);
    }

    static UpstreamResponse open(String str, String str2, String str3) throws IOException {
        UpstreamRequest upstreamRequest = UpstreamRequest.get(str);
        addHeaders(upstreamRequest, str3, null);
        if (str2 != null && str2.length() > 0) {
            upstreamRequest.header("Range", str2);
        }
        return client().execute(upstreamRequest);
    }

    static int probe(String str, String str2) {
        try {
            UpstreamRequest upstreamRequest = UpstreamRequest.get(str);
            addHeaders(upstreamRequest, str2, null);
            upstreamRequest.header("Range", "bytes=0-0");
            UpstreamResponse execute = client().execute(upstreamRequest);
            try {
                int statusCode = execute.statusCode();
                execute.close();
                return statusCode;
            } catch (Throwable th) {
                execute.close();
                throw th;
            }
        } catch (IOException e) {
            return -1;
        }
    }

    public static String getUrl(String str, String str2, String str3) throws IOException {
        UpstreamRequest upstreamRequest = UpstreamRequest.get(str);
        HashMap hashMap = new HashMap();
        if (str3 != null && str3.length() > 0) {
            hashMap.put("Cookie", str3);
        }
        addHeaders(upstreamRequest, str2, hashMap);
        return text(upstreamRequest, str);
    }

    static byte[] postBytes(String str, byte[] bArr, String str2, String str3, int i, int i2) throws IOException {
        UpstreamRequest post = UpstreamRequest.post(str, str3, bArr);
        addHeaders(post, str2, null);
        UpstreamResponse execute = client().execute(post);
        try {
            byte[] readAll = readAll(execute.body());
            if (execute.statusCode() >= 200 && execute.statusCode() < 300) {
                return readAll;
            }
            throw new IOException("HTTP " + execute.statusCode() + " from " + str);
        } finally {
            execute.close();
        }
    }

    static String findInUrl(String str, Pattern pattern, String str2) throws IOException {
        UpstreamRequest upstreamRequest = UpstreamRequest.get(str);
        addHeaders(upstreamRequest, str2, null);
        UpstreamResponse execute = client().execute(upstreamRequest);
        try {
            if (execute.statusCode() >= 200 && execute.statusCode() < 300) {
                InputStreamReader inputStreamReader = new InputStreamReader(execute.body(), "UTF-8");
                char[] cArr = new char[65536];
                StringBuilder sb = new StringBuilder(131072);
                while (true) {
                    int read = inputStreamReader.read(cArr);
                    if (read > 0) {
                        sb.append(cArr, 0, read);
                        Matcher matcher = pattern.matcher(sb);
                        if (matcher.find()) {
                            String group = matcher.group(1);
                            execute.close();
                            return group;
                        }
                        if (sb.length() > 65536) {
                            sb.delete(0, sb.length() - 4096);
                        }
                    } else {
                        return "";
                    }
                }
            }
            throw new IOException("HTTP " + execute.statusCode() + " from " + str);
        } finally {
            execute.close();
        }
    }

    static byte[] getRange(String str, long j, long j2, String str2) throws IOException {
        int read;
        int i = (int) ((j2 - j) + 1);
        IOException iOException = null;
        for (int i2 = 0; i2 < 3; i2++) {
            UpstreamResponse upstreamResponse = null;
            try {
                UpstreamRequest header = UpstreamRequest.get(str).header("Range", "bytes=" + j + "-" + j2);
                addHeaders(header, str2, null);
                UpstreamResponse execute = client().execute(header);
                int statusCode = execute.statusCode();
                if (statusCode != 206 && statusCode != 200) {
                    throw new IOException("HTTP " + statusCode + " for media range");
                }
                InputStream body = execute.body();
                if (statusCode == 200 && j > 0) {
                    long j3 = 0;
                    while (j3 < j) {
                        long skip = body.skip(j - j3);
                        if (skip <= 0) {
                            throw new IOException("Could not skip to media range");
                        }
                        j3 += skip;
                    }
                }
                byte[] bArr = new byte[i];
                int i3 = 0;
                while (i3 < i && (read = body.read(bArr, i3, i - i3)) >= 0) {
                    i3 += read;
                }
                if (i3 != i) {
                    throw new IOException("Short media range: " + i3 + "/" + i);
                }
                if (execute != null) {
                    execute.close();
                }
                return bArr;
            } catch (IOException e) {
                iOException = e;
                if (0 != 0) {
                    upstreamResponse.close();
                }
            } catch (Throwable th) {
                if (0 != 0) {
                    upstreamResponse.close();
                }
                throw th;
            }
        }
        throw iOException;
    }

    private static void addHeaders(UpstreamRequest upstreamRequest, String str, Map map) {
        if (str != null && str.length() > 0) {
            upstreamRequest.header("User-Agent", str);
        }
        if (map != null) {
            for (Map.Entry entry : (Iterable<Map.Entry>) (Iterable) map.entrySet()) {
                String str2 = (String) entry.getKey();
                if (!str2.equalsIgnoreCase("Accept-Encoding") && !str2.equalsIgnoreCase("Content-Length") && !str2.equalsIgnoreCase("Host") && !str2.equalsIgnoreCase("Connection") && entry.getValue() != null && ((String) entry.getValue()).length() > 0) {
                    upstreamRequest.header(str2, (String) entry.getValue());
                }
            }
        }
    }

    private static String text(UpstreamRequest upstreamRequest, String str) throws IOException {
        UpstreamResponse execute = client().execute(upstreamRequest);
        try {
            String str2 = new String(readAll(execute.body()), "UTF-8");
            int statusCode = execute.statusCode();
            if (statusCode >= 200 && statusCode < 300) {
                return str2;
            }
            String substring = str2.length() <= 500 ? str2 : str2.substring(0, 500);
            throw new IOException("HTTP " + statusCode + " from " + str + (substring.length() != 0 ? ": " + substring : ""));
        } finally {
            execute.close();
        }
    }

    private static byte[] readAll(InputStream inputStream) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream(65536);
        byte[] bArr = new byte[16384];
        while (true) {
            int read = inputStream.read(bArr);
            if (read != -1) {
                byteArrayOutputStream.write(bArr, 0, read);
            } else {
                return byteArrayOutputStream.toByteArray();
            }
        }
    }

    public static File cacheFile(File file, String str, String str2) {
        if (file == null) {
            return null;
        }
        File file2 = new File(file, str);
        if (!file2.exists()) {
            file2.mkdirs();
        }
        return new File(file2, str2.replaceAll("[^a-zA-Z0-9_-]", "_") + ".json");
    }

    public static boolean isFresh(File file, long j) {
        return file != null && file.exists() && System.currentTimeMillis() - file.lastModified() < j;
    }

    public static String readFile(File file) throws Exception {
        return new String(readBytes(file), "UTF-8");
    }

    public static void writeFeedCache(File file, String str, boolean z, long j) throws Exception {
        if (file == null) {
            return;
        }
        try {
            writeFile(file, str);
            if (!z) {
                file.setLastModified((System.currentTimeMillis() - j) - 1000);
            }
        } catch (IOException e) {
        }
    }

    public static byte[] readBytes(File file) throws Exception {
        FileInputStream fileInputStream = new FileInputStream(file);
        try {
            return readAll(fileInputStream);
        } finally {
            fileInputStream.close();
        }
    }

    public static void writeBytes(File file, byte[] bArr) throws Exception {
        FileOutputStream fileOutputStream = new FileOutputStream(file);
        try {
            fileOutputStream.write(bArr);
        } finally {
            fileOutputStream.close();
        }
    }

    public static void writeFile(File file, String str) throws Exception {
        if (file == null) {
            return;
        }
        writeBytes(file, str.getBytes("UTF-8"));
    }
}
