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
  public static String VERSION = "1.2.0";

  /**
   * backend service
   */
  public static String BACKEND = "https://serpapi.com";

  /**
   * initialize gson
   */
  private static Gson gson = new Gson();

  /**
   * current backend HTTP path
   */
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
   * Returns HTTP response content as a raw String
   *
   * @param parameter user client parameters
   * @return http response body
   * @throws SerpApiException wraps error message
   */
  public String get(Map<String, String> parameter) throws SerpApiException {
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

    try {
      HttpResponse<String> response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
      
      if (response.statusCode() != 200) {
        triggerSerpApiException(response.body());
      }
      return response.body();
    } catch (IOException | InterruptedException e) {
      throw new SerpApiException(e);
    }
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

    URI uri = URI.create(BACKEND + path);
    HttpRequest request = HttpRequest.newBuilder()
        .uri(uri)
        .timeout(Duration.ofMillis(httpReadTimeout))
        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
        .POST(HttpRequest.BodyPublishers.concat(parts.toArray(new HttpRequest.BodyPublisher[0])))
        .build();

    try {
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        triggerSerpApiException(response.body());
      }
      return response.body();
    } catch (IOException e) {
      throw new SerpApiException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new SerpApiException(e);
    }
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
      throw new SerpApiException("invalid response format: " + content);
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
