package com.foobnix.ai;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

/**
 * The Message Batches endpoints of the Claude API over the app's OkHttp 3 (as {@link AiClient}):
 * create, retrieve, cancel, and the results file read line by line. Claude only: the
 * OpenAI-compatible servers the app talks to have no such endpoint.
 */
public final class AiBatchClient {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient http;
    private final AiSettings settings;
    private volatile Call call;

    public AiBatchClient(AiSettings settings) {
        this.settings = settings;
        this.http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                // a whole book's requests go up at once
                .writeTimeout(300, TimeUnit.SECONDS)
                .readTimeout(300, TimeUnit.SECONDS)
                .build();
    }

    /** Reads the results file one line at a time; called on the thread that downloads it. */
    public interface Lines {
        void on(String line);
    }

    public void cancelCall() {
        final Call c = call;
        if (c != null) {
            c.cancel();
        }
    }

    public AiBatch.Status create(String body) throws IOException {
        return status(request("v1/messages/batches").post(RequestBody.create(JSON, body)).build());
    }

    public AiBatch.Status get(String id) throws IOException {
        return status(request("v1/messages/batches/" + id).get().build());
    }

    public AiBatch.Status cancel(String id) throws IOException {
        return status(request("v1/messages/batches/" + id + "/cancel").post(RequestBody.create(JSON, "")).build());
    }

    /** Every line of the batch's results (JSONL; in any order, keyed by custom_id). */
    public void results(String url, Lines lines) throws IOException {
        final Request request = authorized(new Request.Builder().url(url)).get().build();
        try (Response response = execute(request)) {
            final ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                throw failure(response);
            }
            final BufferedSource source = body.source();
            String line;
            while ((line = source.readUtf8Line()) != null) {
                lines.on(line);
            }
        } catch (AiClient.AiException e) {
            throw e;
        } catch (IOException e) {
            throw notAnswered(e);
        } finally {
            call = null;
        }
    }

    private Request.Builder request(String path) {
        return authorized(new Request.Builder().url(AiClient.endpoint(settings.url, path)));
    }

    private Request.Builder authorized(Request.Builder b) {
        return b.header("x-api-key", settings.apiKey.trim())
                .header("anthropic-version", AiClient.ANTHROPIC_VERSION);
    }

    private AiBatch.Status status(Request request) throws IOException {
        try (Response response = execute(request)) {
            final ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                throw failure(response);
            }
            final AiBatch.Status s = AiBatch.status(body.string());
            if (s == null) {
                throw new AiClient.AiException("unreadable batch answer");
            }
            return s;
        } catch (AiClient.AiException e) {
            throw e;
        } catch (IOException e) {
            throw notAnswered(e);
        } finally {
            call = null;
        }
    }

    /**
     * A call that got no answer, marked like a request's (AiJobs.askOnce): when the server was not
     * reached or the connection broke, the task waits for it without using up its tries.
     */
    private static AiClient.AiException notAnswered(IOException e) {
        final String message = e.getMessage() != null && !e.getMessage().isEmpty() ? e.getMessage() : e.getClass().getSimpleName();
        final AiClient.AiException out = new AiClient.AiException(message, false, true, AiRetry.notReached(e));
        out.initCause(e);
        return out;
    }

    private Response execute(Request request) throws IOException {
        final Call c = http.newCall(request);
        call = c;
        return c.execute();
    }

    private static AiClient.AiException failure(Response response) throws IOException {
        final ResponseBody body = response.body();
        final String text = body == null ? "" : body.string();
        return new AiClient.AiException(AiClient.errorMessage(response.code(), text), false,
                AiClient.retryableStatus(response.code()));
    }
}
