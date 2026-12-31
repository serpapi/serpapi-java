package serpapi;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

/**
 * HTTPS client for Serp API
 */
public class SerpApiHttp {
  // http request configuration
  private int httpConnectionTimeout = 60000;
  private int httpReadTimeout = 60000;

  /**
   * current API version
   */
  public static String VERSION = "1.3.0";

  /**
   * backend service
   */
  public static String BACKEND = "https://serpapi.com";

  /**
   * initialize gson
   */
  private static Gson gson = new Gson();

  /**
   * HTTP path used by {@link #get(Map)}
   *
   * @deprecated {@link SerpApi} passes the path on each call, and no longer
   *     reads or updates this field: it does not show the last endpoint used.
   *     Pass the path to {@link #get(String, Map)} instead.
   */
  @Deprecated
  public String path;

  /**
   * HTTP client
   */
  private HttpClient httpClient;

  /***
   * Constructor
   * @param path HTTP url path
   */
  public SerpApiHttp(String path) {
    this.path = path;
    this.httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(httpConnectionTimeout))
        .build();
  }

  /***
   * Returns HTTP response content as a raw String, using the path given to the constructor
   *
   * @param parameter user client parameters
   * @return http response body
   * @throws SerpApiException wraps error message
   * @deprecated {@link SerpApi} no longer calls this method, so a subclass that
   *     overrides only this one is skipped. Call or override
   *     {@link #get(String, Map)} instead, which takes the path per request.
   */
  @Deprecated
  public String get(Map<String, String> parameter) throws SerpApiException {
    return get(this.path, parameter);
  }

  /***
   * Returns HTTP response content as a raw String
   *
   * The path is passed per call, so concurrent requests to different
   * endpoints on a shared client do not overwrite each other's path.
   *
   * @param path backend HTTP path, such as {@code /search}
   * @param parameter user client parameters
   * @return http response body
   * @throws SerpApiException wraps error message
   */
  public String get(String path, Map<String, String> parameter) throws SerpApiException {
    String query;
    try {
      query = ParameterStringBuilder.getParamsString(parameter);
    } catch (UnsupportedEncodingException e) {
      throw new SerpApiException(e);
    }

    URI uri = URI.create(BACKEND + path + "?" + query);

    HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
        .uri(uri)
        .timeout(Duration.ofMillis(httpReadTimeout))
        .GET();

    String outputFormat = parameter.get("output");
    if (outputFormat != null && outputFormat.startsWith("json")) {
      requestBuilder.header("Content-Type", "application/json");
    }

    return send(requestBuilder);
  }

  /**
   * Upload image data as a multipart/form-data POST request.
   *
   * <p>The image goes in the {@code image} field under {@code filename}; every
   * entry of {@code parameter} is sent as a text field, except {@code image},
   * which would duplicate the file part. Field names and the filename are
   * escaped like browsers do (WHATWG): {@code "}, CR and LF are
   * percent-encoded.</p>
   *
   * <p>The path is passed per call, so concurrent uploads and searches on a
   * shared client do not interfere.</p>
   *
   * @param path backend HTTP path, such as {@code /image}
   * @param parameter multipart text fields, such as {@code api_key}
   * @param image raw image data
   * @param filename uploaded file name; {@code "image"} when null or empty
   * @return HTTP response body
   * @throws SerpApiException on a non-200 response or a connection failure
   */
  public String postMultipart(String path, Map<String, String> parameter, byte[] image, String filename)
      throws SerpApiException {
    if (path == null) {
      throw new IllegalArgumentException("path must not be null");
    }
    if (parameter == null) {
      throw new IllegalArgumentException("parameter must not be null");
    }
    if (image == null) {
      throw new IllegalArgumentException("image must not be null");
    }
    if (filename == null || filename.isEmpty()) {
      filename = "image";
    }
    String boundary = "----SerpApiJava" + UUID.randomUUID();
    List<HttpRequest.BodyPublisher> parts = new ArrayList<>();
    for (Map.Entry<String, String> field : parameter.entrySet()) {
      if (field.getKey() == null) {
        throw new IllegalArgumentException("field name must not be null");
      }
      if ("image".equals(field.getKey())) {
        continue;
      }
      String part = "--" + boundary + "\r\n"
          + "Content-Disposition: form-data; name=\"" + escapeMultipartName(field.getKey()) + "\"\r\n\r\n"
          + (field.getValue() == null ? "" : field.getValue()) + "\r\n";
      parts.add(HttpRequest.BodyPublishers.ofByteArray(part.getBytes(StandardCharsets.UTF_8)));
    }

    String imageHeader = "--" + boundary + "\r\n"
        + "Content-Disposition: form-data; name=\"image\"; filename=\"" + escapeMultipartName(filename) + "\"\r\n"
        + "Content-Type: application/octet-stream\r\n\r\n";
    parts.add(HttpRequest.BodyPublishers.ofByteArray(imageHeader.getBytes(StandardCharsets.UTF_8)));
    parts.add(HttpRequest.BodyPublishers.ofByteArray(image));
    parts.add(HttpRequest.BodyPublishers.ofByteArray(
        ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8)));

    HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
        .uri(URI.create(BACKEND + path))
        .timeout(Duration.ofMillis(httpReadTimeout))
        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
        .POST(HttpRequest.BodyPublishers.concat(parts.toArray(new HttpRequest.BodyPublisher[0])));
    return send(requestBuilder);
  }

  /**
   * Send a request with the library User-Agent and return the response body.
   * Every request goes through here, so GET and multipart POST share the
   * status check and the error format.
   *
   * @param requestBuilder request to send
   * @return HTTP response body of a 2xx response
   * @throws SerpApiException on a non-2xx response or a connection failure
   */
  private String send(HttpRequest.Builder requestBuilder) throws SerpApiException {
    HttpRequest request = requestBuilder.header("User-Agent", userAgent()).build();
    HttpResponse<String> response;
    try {
      response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new SerpApiException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new SerpApiException(e);
    }
    int status = response.statusCode();
    if (status < 200 || status >= 300) {
      throw httpError(request, status, response.body());
    }
    return response.body();
  }

  /**
   * Build the error for a non-2xx response: the server's JSON {@code error}
   * message when there is one, otherwise a body snippet, followed by the HTTP
   * status, method and URL with the {@code api_key} value redacted.
   */
  private static SerpApiException httpError(HttpRequest request, int status, String body) {
    String detail = null;
    try {
      JsonObject element = gson.fromJson(body, JsonObject.class);
      if (element != null && element.has("error")) {
        detail = element.get("error").getAsString();
      }
    } catch (RuntimeException e) {
      // not a JSON object carrying an error message: fall back to the body
    }
    if (detail == null) {
      detail = "invalid response format: " + snippet(body);
    }
    return new SerpApiException(detail + " (HTTP " + status + " from " + request.method() + " "
        + redact(request.uri().toString()) + ")");
  }

  /**
   * Replace the value of every {@code api_key} query parameter in url with
   * {@code REDACTED}, so error messages and logs never expose the key.
   */
  static String redact(String url) {
    return url.replaceAll("([?&]api_key=)[^&#]*", "$1REDACTED");
  }

  /**
   * Shorten a response body for an error message: at most 200 characters,
   * and {@code <empty body>} when there is nothing to show.
   */
  static String snippet(String body) {
    if (body == null || body.isEmpty()) {
      return "<empty body>";
    }
    return body.length() <= 200 ? body : body.substring(0, 200) + "...";
  }

  /**
   * User-Agent sent with every request, for example
   * {@code serpapi-java/1.3.0 java/21.0.5 (Linux; amd64)}: the library
   * version, the Java runtime and the platform, so SerpApi can report library
   * usage.
   */
  static String userAgent() {
    return "serpapi-java/" + VERSION + " java/" + System.getProperty("java.version")
        + " (" + System.getProperty("os.name") + "; " + System.getProperty("os.arch") + ")";
  }

  /**
   * Escape a multipart field name or filename for a quoted header parameter,
   * following the WHATWG multipart/form-data encoding: LF, CR and double
   * quote become %0A, %0D and %22.
   */
  static String escapeMultipartName(String value) {
    return value.replace("\n", "%0A").replace("\r", "%0D").replace("\"", "%22");
  }

  /**
   * trigger a exception on error
   * @param content raw JSON response from serpapi.com
   * @throws SerpApiException wraps error message
   */
  protected void triggerSerpApiException(String content) throws SerpApiException {
    String errorMessage;
    try {
      JsonObject element = gson.fromJson(content, JsonObject.class);
      errorMessage = element.get("error").getAsString();
    } catch (Exception e) {
      throw new SerpApiException("invalid response format: " + snippet(content));
    }
    throw new SerpApiException(errorMessage);
  }

  /**
    * Get the HTTP connection timeout
    * 
    * @return current HTTP connection timeout
    */
  public int getHttpConnectionTimeout() {
    return httpConnectionTimeout;
  }

  /**
   * Set the HTTP connection timeout
   * 
   * @param httpConnectionTimeout set HTTP connection timeout
   */
  public void setHttpConnectionTimeout(int httpConnectionTimeout) {
    this.httpConnectionTimeout = httpConnectionTimeout;
    // Recreate client with new timeout
    this.httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(httpConnectionTimeout))
        .build();
  }

  /**
   * Get the HTTP read timeout
   * 
   * @return current HTTP read timeout
   */
  public int getHttpReadTimeout() {
    return httpReadTimeout;
  }

  /**
   * Set the HTTP read timeout
   * 
   * @param httpReadTimeout set HTTP read timeout
   */
  public void setHttpReadTimeout(int httpReadTimeout) {
    this.httpReadTimeout = httpReadTimeout;
  }

}
