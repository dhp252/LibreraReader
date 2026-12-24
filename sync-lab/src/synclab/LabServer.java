package synclab;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The WebDAV server both devices talk to over real HTTP, each through a door (port) of its own, so
 * one can be offline, cut off in the middle of a sync, or overtaken by the other between two
 * requests. The files are kept here in memory, or on a real server behind it ({@code upstream}).
 */
final class LabServer implements AutoCloseable {

    private static final class Item {
        final byte[] data;
        final String etag;
        final long modified;

        Item(byte[] data, String etag) {
            this.data = data;
            this.etag = etag;
            this.modified = System.currentTimeMillis() / 1000 * 1000;
        }
    }

    final class Door {
        final HttpServer http;
        volatile boolean online = true;
        /** Requests left before {@link #then} runs; -1: none. */
        private int countdown = -1;
        private Runnable then;
        /** The next upload is stored but its answer never arrives. */
        volatile boolean loseAnswer;

        Door() throws IOException {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            http.createContext("/", this::handle);
            http.setExecutor(threads);
            http.start();
        }

        String url() {
            return "http://127.0.0.1:" + http.getAddress().getPort() + base;
        }

        /** @return whether what was to run before is still waiting, and dropped now */
        synchronized boolean after(int requests, Runnable r) {
            final boolean waited = then != null;
            countdown = requests;
            then = r;
            return waited;
        }

        private synchronized Runnable due() {
            if (then == null || countdown-- > 0) {
                return null;
            }
            final Runnable r = then;
            then = null;
            return r;
        }

        private void handle(HttpExchange x) throws IOException {
            final Runnable r = due();
            if (r != null) {
                r.run();
            }
            if (!online) {
                x.close();
                return;
            }
            // with a real server behind it the door carries its password: this run's folder, nothing else
            final String asked = x.getRequestURI().normalize().getRawPath();
            if (!asked.equals(base) && !asked.startsWith(base + "/") || asked.toLowerCase(Locale.ROOT).contains("%2e")) {
                x.sendResponseHeaders(403, -1);
                x.close();
                return;
            }
            final byte[] body = x.getRequestBody().readAllBytes();
            try {
                final Answer a = upstream == null ? answer(x, body) : forward(x, body);
                if (loseAnswer && x.getRequestMethod().equals("PUT")) {
                    loseAnswer = false;
                    x.close();
                    return;
                }
                if (a.type != null) {
                    x.getResponseHeaders().set("Content-Type", a.type);
                }
                send(x, a);
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                x.close();
            }
        }
    }

    private static void send(HttpExchange x, Answer a) {
        try {
            x.sendResponseHeaders(a.code, a.body.length == 0 ? -1 : a.body.length);
            if (a.body.length > 0) {
                x.getResponseBody().write(a.body);
            }
        } catch (IOException e) {
            // the device hung up before the answer, as it may on a real network
        }
    }

    private static final class Answer {
        final int code;
        final byte[] body;
        final String type;

        Answer(int code, byte[] body, String type) {
            this.code = code;
            this.body = body;
            this.type = type;
        }

        Answer(int code) {
            this(code, new byte[0], null);
        }
    }

    private final ExecutorService threads = Executors.newCachedThreadPool(r -> {
        final Thread t = new Thread(r, "lab server");
        t.setDaemon(true);
        return t;
    });
    private final TreeMap<String, Item> files = new TreeMap<>();
    private int etags;
    private final String upstream;
    private final String authorization;
    private final String base;
    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    /** @param upstream a folder on a real server ("https://host/dav/scratch"), or null */
    LabServer(String upstream, String authorization, String run) throws IOException {
        this.upstream = upstream;
        this.authorization = authorization;
        this.base = upstream == null ? "/dav" : URI.create(upstream).getRawPath().replaceAll("/+$", "") + "/" + run;
        if (upstream == null) {
            files.put("dav", null);
        } else {
            final int code = send("MKCOL", base + "/", new byte[0], Map.of()).statusCode();
            if (code / 100 != 2) {
                throw new IOException("cannot create the scratch folder " + base + ": " + code);
            }
        }
    }

    Door door() throws IOException {
        return new Door();
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body, Map<String, String> headers) throws IOException {
        final HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(upstream).resolve(path))
                .method(method, body.length == 0 && !method.equals("PUT") ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        headers.forEach(b::header);
        if (authorization != null) {
            b.header("Authorization", authorization);
        }
        try {
            return CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }

    private Answer forward(HttpExchange x, byte[] body) throws IOException {
        final Map<String, String> headers = new TreeMap<>();
        for (String h : new String[]{"Depth", "If-Match", "If-None-Match", "Content-Type"}) {
            final String v = x.getRequestHeaders().getFirst(h);
            if (v != null) {
                headers.put(h, v);
            }
        }
        final HttpResponse<byte[]> r = send(x.getRequestMethod(), x.getRequestURI().normalize().getRawPath(), body, headers);
        return new Answer(r.statusCode(), r.body(), r.headers().firstValue("Content-Type").orElse(null));
    }

    private synchronized Answer answer(HttpExchange x, byte[] body) {
        final String path = x.getRequestURI().getPath().replaceAll("^/+|/+$", "");
        final boolean exists = files.containsKey(path);
        final Item item = files.get(path);
        switch (x.getRequestMethod()) {
            case "PROPFIND":
                return exists ? new Answer(207, list(path, "1".equals(x.getRequestHeaders().getFirst("Depth"))), "application/xml") : new Answer(404);
            case "GET":
                return item != null ? new Answer(200, item.data, "application/octet-stream") : new Answer(404);
            case "PUT": {
                final String match = x.getRequestHeaders().getFirst("If-Match");
                final String none = x.getRequestHeaders().getFirst("If-None-Match");
                if (match != null && (item == null || !item.etag.equals(match)) || none != null && item != null) {
                    return new Answer(412);
                }
                if (!files.containsKey(path.substring(0, path.lastIndexOf('/')))) {
                    return new Answer(409);
                }
                files.put(path, new Item(body, "\"" + (++etags) + "\""));
                return new Answer(201);
            }
            case "MKCOL":
                if (exists) {
                    return new Answer(405);
                }
                files.put(path, null);
                return new Answer(201);
            case "DELETE":
                files.keySet().removeIf(p -> p.equals(path) || p.startsWith(path + "/"));
                return new Answer(exists ? 204 : 404);
            default:
                return new Answer(501);
        }
    }

    private byte[] list(String path, boolean children) {
        final StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\">");
        for (Map.Entry<String, Item> e : files.entrySet()) {
            final String p = e.getKey();
            if (!p.equals(path) && !(children && p.startsWith(path + "/") && p.indexOf('/', path.length() + 1) < 0)) {
                continue;
            }
            final Item i = e.getValue();
            out.append("<d:response><d:href>/").append(encode(p)).append(i == null ? "/" : "").append("</d:href><d:propstat><d:prop>");
            if (i == null) {
                out.append("<d:resourcetype><d:collection/></d:resourcetype>");
            } else {
                final SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("GMT"));
                out.append("<d:resourcetype/><d:getcontentlength>").append(i.data.length).append("</d:getcontentlength><d:getlastmodified>")
                        .append(f.format(new Date(i.modified))).append("</d:getlastmodified><d:getetag>").append(i.etag).append("</d:getetag>");
            }
            out.append("</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>");
        }
        return out.append("</d:multistatus>").toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String encode(String p) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte b : p.getBytes(StandardCharsets.UTF_8)) {
            final char c = (char) (b & 0xff);
            if (c < 128 && (Character.isLetterOrDigit(c) || "/-_.~".indexOf(c) >= 0)) {
                out.write(b);
            } else {
                out.writeBytes(String.format("%%%02X", (int) c).getBytes(StandardCharsets.US_ASCII));
            }
        }
        return out.toString(StandardCharsets.US_ASCII);
    }

    @Override
    public void close() throws IOException {
        if (upstream != null) {
            send("DELETE", base + "/", new byte[0], Map.of());
        }
        threads.shutdownNow();
    }
}
