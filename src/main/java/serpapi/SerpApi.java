package serpapi;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.HashMap;

/**
 * SerpApi wraps HTTP interaction with the service serpapi.com
 */
public class SerpApi {

 /** 
  * client parameters
  */
  public Map<String, String> parameter;

  // initialize gson
  private static Gson gson = new Gson();

  /**
  * https client implementation for Java 7+
  */
  public SerpApiHttp client;

  /**
   * default HTTP client timeout
   *
   * Applied to both connecting and reading. Some engines, home_depot in
   * particular, regularly take longer than a minute to respond.
   */
  public Integer timeout = 120000;

  /***
   * Constructor
   *
   * @param parameter default search parameter should include {"api_key": "secret_api_key", "engine": "google" }
   */
  public SerpApi(Map<String, String> parameter) {
    this.parameter = parameter;
    this.client = new SerpApiHttp("/search");
    this.client.setHttpConnectionTimeout(this.timeout);
    this.client.setHttpReadTimeout(this.timeout);
  }

  /***
   * Constructor without arguments
   */
  public SerpApi() {
    this.parameter = new HashMap<>();
    this.client = new SerpApiHttp("/search");
    this.client.setHttpConnectionTimeout(this.timeout);
    this.client.setHttpReadTimeout(this.timeout);
  }

  /***
   * Returns HTML search results as a raw HTML String
   * 
   * @param parameter html search parameter
   * @return raw HTML response from the client engine for custom parsing
   * @throws SerpApiException wraps backend error message
   */
  public String html(Map<String, String> parameter) throws SerpApiException {
    return get("/search", "html", parameter);
  }

  /***
   * Returns search results as a raw markdown String
   *
   * The markdown format is produced by the backend and intended for LLM and
   * agent consumption. It is returned unparsed, like html().
   *
   * @param parameter markdown search parameter
   * @return raw markdown response from the client engine
   * @throws SerpApiException wraps backend error message
   */
  public String markdown(Map<String, String> parameter) throws SerpApiException {
    return get("/search", "md", parameter);
  }

  /***
   * Returns search results as JSON object
   * 
   * @param parameter custom search parameter which override the default parameter provided in the constructor
   * @return JsonObject search results parent node
   * @throws SerpApiException wraps backend error message
   */
  public JsonObject search(Map<String, String> parameter) throws SerpApiException {
    return json("/search", parameter);
  }

  /**
   * Upload an image to the Image API.
   *
   * <p>The returned {@code image_id} can be supplied to engines that support
   * uploaded images, such as Google Lens. Uploaded images expire after 10
   * minutes. Supported formats are JPG/JPEG, PNG, and WebP, up to 500 KB.
   * The file is uploaded under its own name, for example {@code photo.png}.</p>
   *
   * @param image local image path
   * @return response containing the temporary {@code image_id}
   * @throws SerpApiException if the file cannot be read, or on a backend or connection error
   */
  public JsonObject uploadImage(Path image) throws SerpApiException {
    return uploadImage(image, null);
  }

  /**
   * Upload an image with additional multipart form fields. A custom
   * {@code api_key} or {@code source} in {@code parameter} overrides the
   * constructor value.
   *
   * @param image local image path
   * @param parameter additional Image API fields, may be null
   * @return response containing the temporary {@code image_id}
   * @throws SerpApiException if the file cannot be read, or on a backend or connection error
   */
  public JsonObject uploadImage(Path image, Map<String, String> parameter) throws SerpApiException {
    if (image == null) {
      throw new IllegalArgumentException("image must not be null");
    }
    byte[] data;
    try {
      data = Files.readAllBytes(image);
    } catch (NoSuchFileException e) {
      throw new SerpApiException("image file not found: " + image);
    } catch (IOException e) {
      throw new SerpApiException(e);
    }
    Path filename = image.getFileName();
    return uploadImage(data, filename == null ? null : filename.toString(), parameter);
  }

  /**
   * Upload raw image data to the Image API, under the filename {@code image}.
   *
   * @param image raw image data
   * @return response containing the temporary {@code image_id}
   * @throws SerpApiException wraps backend or connection errors
   */
  public JsonObject uploadImage(byte[] image) throws SerpApiException {
    return uploadImage(image, null, null);
  }

  /**
   * Upload raw image data with additional multipart form fields, under the
   * filename {@code image}. A custom {@code api_key} or {@code source} in
   * {@code parameter} overrides the constructor value.
   *
   * @param image raw image data
   * @param parameter additional Image API fields, may be null
   * @return response containing the temporary {@code image_id}
   * @throws SerpApiException wraps backend or connection errors
   */
  public JsonObject uploadImage(byte[] image, Map<String, String> parameter)
      throws SerpApiException {
    return uploadImage(image, null, parameter);
  }

  /**
   * Upload raw image data under the given filename, for example
   * {@code photo.png}. Directory components are dropped, and a null or empty
   * filename is uploaded as {@code image}. A custom {@code api_key} or
   * {@code source} in {@code parameter} overrides the constructor value.
   *
   * @param image raw image data
   * @param filename uploaded file name, may be null
   * @param parameter additional Image API fields, may be null
   * @return response containing the temporary {@code image_id}
   * @throws SerpApiException wraps backend or connection errors
   */
  public JsonObject uploadImage(byte[] image, String filename, Map<String, String> parameter)
      throws SerpApiException {
    if (image == null) {
      throw new IllegalArgumentException("image must not be null");
    }
    Map<String, String> form = new HashMap<>();
    // The Image API takes no search parameters: only the key and the caller's
    // source are carried over from the constructor.
    for (String key : new String[] {"api_key", "source"}) {
      if (this.parameter.containsKey(key)) {
        form.put(key, this.parameter.get(key));
      }
    }
    if (parameter != null) {
      form.putAll(parameter);
    }
    return parseJson(this.client.postMultipart("/image", form, image, baseName(filename)));
  }

  /**
   * Upload an image read from a stream under the given filename, like
   * {@link #uploadImage(byte[], String, Map)}. The stream is read to the end
   * but not closed.
   *
   * @param image image stream
   * @param filename uploaded file name, may be null
   * @param parameter additional Image API fields, may be null
   * @return response containing the temporary {@code image_id}
   * @throws SerpApiException if the stream cannot be read, or on a backend or connection error
   */
  public JsonObject uploadImage(InputStream image, String filename, Map<String, String> parameter)
      throws SerpApiException {
    if (image == null) {
      throw new IllegalArgumentException("image must not be null");
    }
    try {
      return uploadImage(image.readAllBytes(), filename, parameter);
    } catch (IOException e) {
      throw new SerpApiException(e);
    }
  }

  // Last path segment of filename, with either separator, or null when none is left.
  private static String baseName(String filename) {
    if (filename == null) {
      return null;
    }
    String name = filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
    return name.isEmpty() ? null : name;
  }

  /***
   * Return location using Location API
   * 
   * @param parameter must include {q: "city", limit: 3}
   * @return JsonObject location using Location API
   * @throws SerpApiException wraps backend error message
   */
  public JsonArray location(Map<String, String> parameter) throws SerpApiException {
    String content = get("/locations.json", "json", parameter);
    JsonElement element = parseElement(content);
    // An error is reported as an object, where a successful call returns an array.
    if (element.isJsonObject() && element.getAsJsonObject().has("error")) {
      this.client.triggerSerpApiException(content);
    }
    if (!element.isJsonArray()) {
      throw invalidResponse(content);
    }
    return element.getAsJsonArray();
  }

  /***
   * Retrieve search result from the Search Archive API
   * 
   * @param id search unique identifier
   * @return JsonObject client result
   * @throws SerpApiException wraps backend error message
   */
  public JsonObject searchArchive(String id) throws SerpApiException {
    return json("/searches/" + id + ".json", null);
  }

  /***
   * Get account information using Account API
   * 
   * @param parameter Map including the api_key if not set in the default client parameter
   * @return JsonObject account information
   * @throws SerpApiException wraps backend error message
   */
  public JsonObject account(Map<String, String> parameter) throws SerpApiException {
    return json("/account.json", parameter);
  }

  /***
   * Get account information using Account API
   * 
   * @return JsonObject account information
   * @throws SerpApiException wraps backend error message
   */
  public JsonObject account() throws SerpApiException {
    return json("/account.json", null);
  }  

    /***
   * Convert HTTP content to JsonValue
   * 
   * @param content raw JSON HTTP response
   * @return JsonObject created by gson parser
   */
  private JsonObject json(String endpoint, Map<String, String> parameter) throws SerpApiException {
    return parseJson(get(endpoint, "json", parameter));
  }

  private JsonObject parseJson(String content) throws SerpApiException {
    JsonElement element = parseElement(content);
    if (!element.isJsonObject()) {
      throw invalidResponse(content);
    }
    JsonObject result = element.getAsJsonObject();
    // SerpApi reports some failures in the body of an HTTP 200 response, so the
    // status code alone is not enough to tell success from failure.
    if (result.has("error")) {
      this.client.triggerSerpApiException(content);
    }
    return result;
  }

  // Parse a response body, raising SerpApiException instead of a Gson or null
  // pointer exception when an HTTP 200 body is empty or not JSON.
  private static JsonElement parseElement(String content) throws SerpApiException {
    JsonElement element;
    try {
      element = gson.fromJson(content, JsonElement.class);
    } catch (JsonParseException e) {
      throw invalidResponse(content);
    }
    if (element == null || element.isJsonNull()) {
      throw invalidResponse(content);
    }
    return element;
  }

  private static SerpApiException invalidResponse(String content) {
    return new SerpApiException("invalid response format: " + SerpApiHttp.snippet(content));
  }

  /***
   * Get the HTTP client used for requests
   * 
   * @return http client
   */
  public SerpApiHttp getClient() {
    return this.client;
  }

  /***
   * Build a serp API query by expanding existing parameters
   *
   * @param path backend HTTP path
   * @param output type of output format (json, html, md)
   * @param parameter custom search parameter which override the default parameter provided in the constructor
   * @return format parameter hash map
   * @throws SerpApiException wraps backend error message
   */
  public String get(String path, String output, Map<String, String> parameter) throws SerpApiException {
    // Update path for the client
    this.client.path = path;

    // create HTTP query
    Map<String, String> query = new HashMap<>();

    if (path.startsWith("/searches")) {
      // Only preserve API_KEY
      query.put("api_key", this.parameter.get("api_key"));
    } else {
      // Merge default parameter
      query.putAll(this.parameter);
    }

    // override default parameter with custom parameter
    if (parameter != null) {
      query.putAll(parameter);
    }

    // Set current programming language
    query.put("source", "java");

    // Set output format
    query.put("output", output);

    return this.client.get(query);
  }

}
