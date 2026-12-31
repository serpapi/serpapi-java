package serpapi;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * Test SerpApi.uploadImage() and the multipart request behind it.
 *
 * Most tests are offline: they stub the HTTP client or run a local HTTP
 * server. The tests ending in "Live" call serpapi.com and return early
 * without SERPAPI_KEY.
 */
public class ImageApiTest {

  /** Stubbed HTTP client that records the upload it was asked to send. */
  private static class RecordingHttp extends SerpApiHttp {
    String recordedPath;
    Map<String, String> recorded;
    byte[] recordedImage;
    String recordedFilename;
    String response = "{\"message\":\"Image uploaded successfully.\",\"image_id\":\"image-123\"}";

    RecordingHttp() {
      super("/search");
    }

    @Override
    public String postMultipart(String path, Map<String, String> parameter, byte[] image, String filename) {
      recordedPath = path;
      recorded = parameter;
      recordedImage = image;
      recordedFilename = filename;
      return response;
    }
  }

  /** Local HTTP server answering every request with a fixed status and body. */
  private static class LocalServer implements AutoCloseable {
    final HttpServer server;
    final AtomicReference<String> contentType = new AtomicReference<>();
    final AtomicReference<String> body = new AtomicReference<>();
    final AtomicReference<String> path = new AtomicReference<>();
    final AtomicInteger misrouted = new AtomicInteger();
    final String originalBackend = SerpApiHttp.BACKEND;
    volatile int status = 200;
    volatile String reply = "{\"image_id\":\"local-test\"}";

    LocalServer() throws Exception {
      server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
      server.createContext("/", exchange -> {
        String method = exchange.getRequestMethod();
        String requestPath = exchange.getRequestURI().getPath();
        if (!("POST".equals(method) && "/image".equals(requestPath))
            && !("GET".equals(method) && "/search".equals(requestPath))) {
          misrouted.incrementAndGet();
        }
        path.set(requestPath);
        contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
        body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] response = reply.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
      });
      server.setExecutor(Executors.newFixedThreadPool(4));
      server.start();
      SerpApiHttp.BACKEND = "http://localhost:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
      SerpApiHttp.BACKEND = originalBackend;
      server.stop(0);
    }
  }

  private static SerpApi client(RecordingHttp http) {
    Map<String, String> defaults = new HashMap<>();
    defaults.put("api_key", "client-key");
    defaults.put("engine", "google_lens");
    SerpApi client = new SerpApi(defaults);
    client.client = http;
    return client;
  }

  private static Path fixture() throws Exception {
    return Path.of(ImageApiTest.class.getResource("/serpapi-logo.png").toURI());
  }

  @Test
  public void uploadsPathUnderItsFilename() throws Exception {
    Path image = Files.createTempFile("serpapi-image-", ".png");
    byte[] imageData = new byte[] {1, 2, 3};
    Files.write(image, imageData);
    try {
      RecordingHttp http = new RecordingHttp();
      JsonObject result = client(http).uploadImage(image);

      assertEquals("image-123", result.get("image_id").getAsString());
      assertArrayEquals(imageData, http.recordedImage);
      assertEquals("/image", http.recordedPath);
      assertEquals(image.getFileName().toString(), http.recordedFilename);
      assertEquals("client-key", http.recorded.get("api_key"));
      assertFalse(http.recorded.containsKey("engine"));
    } finally {
      Files.deleteIfExists(image);
    }
  }

  @Test
  @SuppressWarnings("deprecation") // reads SerpApiHttp.path
  public void uploadDoesNotChangeSharedClientPath() throws Exception {
    RecordingHttp http = new RecordingHttp();
    client(http).uploadImage(new byte[] {1});

    assertEquals("/search", http.path);
  }

  @Test
  public void acceptsRawBytesAndCustomFormFields() throws Exception {
    byte[] image = new byte[] {1, 2, 3};
    Map<String, String> fields = new HashMap<>();
    fields.put("api_key", "request-key");
    fields.put("zero_trace", "true");
    RecordingHttp http = new RecordingHttp();

    JsonObject result = client(http).uploadImage(image, fields);

    assertEquals("image-123", result.get("image_id").getAsString());
    assertSame(image, http.recordedImage);
    assertNull(http.recordedFilename);
    assertEquals("request-key", http.recorded.get("api_key"));
    assertEquals("true", http.recorded.get("zero_trace"));
  }

  @Test
  public void acceptsRawBytesWithFilename() throws Exception {
    RecordingHttp http = new RecordingHttp();
    SerpApi client = client(http);

    client.uploadImage(new byte[] {1}, "photo.png", null);
    assertEquals("photo.png", http.recordedFilename);

    client.uploadImage(new byte[] {1}, "/tmp/pictures/photo.jpg", null);
    assertEquals("photo.jpg", http.recordedFilename);

    client.uploadImage(new byte[] {1}, "C:\\pictures\\photo.webp", null);
    assertEquals("photo.webp", http.recordedFilename);

    client.uploadImage(new byte[] {1}, "", null);
    assertNull(http.recordedFilename);
  }

  @Test
  public void acceptsInputStreamWithFilename() throws Exception {
    RecordingHttp http = new RecordingHttp();
    InputStream image = new ByteArrayInputStream(new byte[] {4, 5, 6});

    JsonObject result = client(http).uploadImage(image, "stream.png", null);

    assertEquals("image-123", result.get("image_id").getAsString());
    assertArrayEquals(new byte[] {4, 5, 6}, http.recordedImage);
    assertEquals("stream.png", http.recordedFilename);
    assertEquals("client-key", http.recorded.get("api_key"));
  }

  @Test
  public void forwardsConstructorSource() throws Exception {
    Map<String, String> defaults = new HashMap<>();
    defaults.put("api_key", "client-key");
    defaults.put("source", "my-app");
    defaults.put("engine", "google_lens");
    SerpApi client = new SerpApi(defaults);
    RecordingHttp http = new RecordingHttp();
    client.client = http;

    client.uploadImage(new byte[] {1});
    assertEquals("my-app", http.recorded.get("source"));
    assertFalse(http.recorded.containsKey("engine"));

    Map<String, String> fields = new HashMap<>();
    fields.put("source", "per-call");
    client.uploadImage(new byte[] {1}, fields);
    assertEquals("per-call", http.recorded.get("source"));
    assertEquals("my-app", defaults.get("source"));
  }

  @Test
  public void noSourceUnlessGiven() throws Exception {
    RecordingHttp http = new RecordingHttp();
    client(http).uploadImage(new byte[] {1});

    assertFalse(http.recorded.containsKey("source"));
  }

  @Test
  public void missingFileRaisesClearError() {
    Path missing = Path.of("does-not-exist", "missing.png");
    RecordingHttp http = new RecordingHttp();
    try {
      client(http).uploadImage(missing);
      fail("expected SerpApiException");
    } catch (SerpApiException e) {
      assertEquals("image file not found: " + missing, e.getMessage());
    }
    assertNull("nothing must be sent", http.recorded);
  }

  @Test
  @SuppressWarnings("deprecation") // reads SerpApiHttp.path
  public void httpClientSendsMultipartBody() throws Exception {
    try (LocalServer server = new LocalServer()) {
      // The client's own path is /search: postMultipart must use the path it is given.
      SerpApiHttp http = new SerpApiHttp("/search");
      Map<String, String> fields = new HashMap<>();
      fields.put("api_key", "test-key");
      fields.put("image", "ignored-text");
      byte[] image = "fake-png-data".getBytes(StandardCharsets.UTF_8);

      assertTrue(http.postMultipart("/image", fields, image, "logo.png").contains("local-test"));
      String body = server.body.get();
      assertEquals("/image", server.path.get());
      assertEquals("/search", http.path);
      assertTrue(server.contentType.get().startsWith("multipart/form-data; boundary="));
      assertTrue(body.contains("name=\"api_key\"\r\n\r\ntest-key"));
      assertTrue(body.contains("name=\"image\"; filename=\"logo.png\""));
      assertTrue(body.contains("Content-Type: application/octet-stream"));
      assertTrue(body.contains("fake-png-data"));
      assertFalse(body.contains("ignored-text"));
      assertEquals(body.indexOf("form-data; name=\"image\""), body.lastIndexOf("form-data; name=\"image\""));
    }
  }

  @Test
  public void httpClientDefaultsFilenameToImage() throws Exception {
    try (LocalServer server = new LocalServer()) {
      new SerpApiHttp("/search").postMultipart("/image", new HashMap<>(), new byte[] {1}, null);
      assertTrue(server.body.get().contains("name=\"image\"; filename=\"image\""));

      new SerpApiHttp("/search").postMultipart("/image", new HashMap<>(), new byte[] {1}, "");
      assertTrue(server.body.get().contains("name=\"image\"; filename=\"image\""));
    }
  }

  @Test
  public void httpClientEscapesFilenameAndFieldNames() throws Exception {
    try (LocalServer server = new LocalServer()) {
      Map<String, String> fields = new HashMap<>();
      fields.put("a\"b\r\nc", "value");

      new SerpApiHttp("/search").postMultipart("/image", fields, new byte[] {1}, "my \"cat\"\r\n.png");
      String body = server.body.get();

      assertTrue(body.contains("name=\"image\"; filename=\"my %22cat%22%0D%0A.png\""));
      assertTrue(body.contains("name=\"a%22b%0D%0Ac\"\r\n\r\nvalue"));
      assertFalse(body.contains("my \"cat\""));
    }
  }

  @Test
  public void escapeMultipartNameFollowsWhatwg() {
    assertEquals("plain.png", SerpApiHttp.escapeMultipartName("plain.png"));
    assertEquals("%22%0D%0A", SerpApiHttp.escapeMultipartName("\"\r\n"));
    assertEquals("back\\slash", SerpApiHttp.escapeMultipartName("back\\slash"));
    assertEquals("caf\u00e9.png", SerpApiHttp.escapeMultipartName("caf\u00e9.png"));
  }

  @Test
  public void nonOkResponseRaisesApiError() throws Exception {
    try (LocalServer server = new LocalServer()) {
      server.status = 401;
      server.reply = "{\"error\":\"Invalid API key. Your API key should be here: https://serpapi.com/manage-api-key\"}";
      try {
        new SerpApiHttp("/search").postMultipart("/image", new HashMap<>(), new byte[] {1}, null);
        fail("expected SerpApiException");
      } catch (SerpApiException e) {
        assertTrue(e.getMessage(), e.getMessage().startsWith("Invalid API key."));
      }
    }
  }

  @Test
  public void nonOkResponseWithoutJsonRaises() throws Exception {
    try (LocalServer server = new LocalServer()) {
      server.status = 502;
      server.reply = "<html>Bad gateway</html>";
      Map<String, String> defaults = new HashMap<>();
      defaults.put("api_key", "secret-key");
      try {
        new SerpApi(defaults).uploadImage(new byte[] {1});
        fail("expected SerpApiException");
      } catch (SerpApiException e) {
        assertEquals("invalid response format: <html>Bad gateway</html> (HTTP 502 from POST "
            + SerpApiHttp.BACKEND + "/image)", e.getMessage());
        assertFalse(e.getMessage().contains("secret-key"));
      }
    }
  }

  @Test
  public void networkFailureRaises() throws Exception {
    String originalBackend = SerpApiHttp.BACKEND;
    HttpServer closed = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    int port = closed.getAddress().getPort();
    closed.stop(0);
    try {
      SerpApiHttp.BACKEND = "http://localhost:" + port;
      new SerpApiHttp("/search").postMultipart("/image", new HashMap<>(), new byte[] {1}, null);
      fail("expected SerpApiException");
    } catch (SerpApiException e) {
      assertNotNull(e.getCause());
    } finally {
      SerpApiHttp.BACKEND = originalBackend;
    }
  }

  @Test
  public void concurrentUploadsAndSearchesKeepTheirPaths() throws Exception {
    try (LocalServer server = new LocalServer()) {
      Map<String, String> defaults = new HashMap<>();
      defaults.put("api_key", "test-key");
      SerpApi shared = new SerpApi(defaults);
      AtomicInteger failures = new AtomicInteger();
      Thread uploader = new Thread(() -> {
        for (int i = 0; i < 100; i++) {
          try {
            shared.uploadImage(new byte[] {1});
          } catch (SerpApiException e) {
            failures.incrementAndGet();
          }
        }
      });
      Thread searcher = new Thread(() -> {
        for (int i = 0; i < 100; i++) {
          try {
            shared.search(new HashMap<>());
          } catch (SerpApiException e) {
            failures.incrementAndGet();
          }
        }
      });
      uploader.start();
      searcher.start();
      uploader.join();
      searcher.join();

      assertEquals(0, server.misrouted.get());
      assertEquals(0, failures.get());
    }
  }

  @Test
  public void rejectsInvalidArguments() throws Exception {
    SerpApi client = client(new RecordingHttp());
    assertThrowsIllegalArgument(() -> client.uploadImage((Path) null));
    assertThrowsIllegalArgument(() -> client.uploadImage((byte[]) null));
    assertThrowsIllegalArgument(() -> client.uploadImage((InputStream) null, "a.png", null));

    SerpApiHttp http = new SerpApiHttp("/search");
    assertThrowsIllegalArgument(() -> http.postMultipart(null, new HashMap<>(), new byte[] {1}, null));
    assertThrowsIllegalArgument(() -> http.postMultipart("/image", null, new byte[] {1}, null));
    assertThrowsIllegalArgument(() -> http.postMultipart("/image", new HashMap<>(), null, null));
    Map<String, String> nullName = new HashMap<>();
    nullName.put(null, "value");
    assertThrowsIllegalArgument(() -> http.postMultipart("/image", nullName, new byte[] {1}, null));
  }

  @Test
  public void streamReadErrorRaises() {
    InputStream broken = new InputStream() {
      @Override
      public int read() throws java.io.IOException {
        throw new java.io.IOException("disk on fire");
      }
    };
    RecordingHttp http = new RecordingHttp();
    try {
      client(http).uploadImage(broken, "a.png", null);
      fail("expected SerpApiException");
    } catch (SerpApiException e) {
      assertTrue(e.getMessage(), e.getMessage().contains("disk on fire"));
    }
    assertNull("nothing must be sent", http.recorded);
  }

  @Test
  public void httpClientSendsNullFieldValueAsEmpty() throws Exception {
    try (LocalServer server = new LocalServer()) {
      Map<String, String> fields = new HashMap<>();
      fields.put("zero_trace", null);
      new SerpApiHttp("/search").postMultipart("/image", fields, new byte[] {1}, null);
      assertTrue(server.body.get().contains("name=\"zero_trace\"\r\n\r\n\r\n"));
    }
  }

  private interface Call {
    void run() throws Exception;
  }

  private static void assertThrowsIllegalArgument(Call call) throws Exception {
    try {
      call.run();
      fail("expected IllegalArgumentException");
    } catch (IllegalArgumentException e) {
      assertTrue(e.getMessage().endsWith("must not be null"));
    }
  }

  @Test
  public void raisesErrorReturnedByImageApi() {
    RecordingHttp http = new RecordingHttp();
    http.response = "{\"error\":\"Unsupported image format.\"}";

    try {
      client(http).uploadImage(new byte[0]);
      fail("expected SerpApiException");
    } catch (SerpApiException e) {
      assertEquals("Unsupported image format.", e.getMessage());
    }
  }

  // doc: https://serpapi.com/image-api
  // The Image API is free: this test spends no search credit.
  @Test
  public void uploadImageLive() throws Exception {
    if (System.getenv("SERPAPI_KEY") == null) {
      System.out.println("skip uploadImageLive: SERPAPI_KEY is not set");
      return;
    }
    Map<String, String> auth = new HashMap<>();
    auth.put("api_key", System.getenv("SERPAPI_KEY"));
    SerpApi client = new SerpApi(auth);

    JsonObject upload = client.uploadImage(fixture());
    String imageId = upload.get("image_id").getAsString();
    assertFalse(imageId.isEmpty());
    System.out.println("uploadImageLive path image_id: " + imageId);

    // the api_key can be given per call instead of on the client
    Map<String, String> parameter = new HashMap<>();
    parameter.put("api_key", System.getenv("SERPAPI_KEY"));
    try (InputStream image = Files.newInputStream(fixture())) {
      JsonObject streamed = new SerpApi().uploadImage(image, "serpapi-logo.png", parameter);
      String streamedId = streamed.get("image_id").getAsString();
      assertFalse(streamedId.isEmpty());
      System.out.println("uploadImageLive stream image_id: " + streamedId);
    }
  }

  // doc: https://serpapi.com/google-lens-api
  // This test spends one search credit.
  @Test
  public void uploadImageGoogleLensLive() throws Exception {
    if (System.getenv("SERPAPI_KEY") == null) {
      System.out.println("skip uploadImageGoogleLensLive: SERPAPI_KEY is not set");
      return;
    }
    Map<String, String> auth = new HashMap<>();
    auth.put("api_key", System.getenv("SERPAPI_KEY"));
    SerpApi client = new SerpApi(auth);

    String imageId = client.uploadImage(fixture()).get("image_id").getAsString();
    assertFalse(imageId.isEmpty());

    Map<String, String> parameter = new HashMap<>();
    parameter.put("engine", "google_lens");
    parameter.put("image_id", imageId);
    JsonObject results = client.search(parameter);
    JsonObject metadata = results.getAsJsonObject("search_metadata");
    System.out.println("uploadImageGoogleLensLive search_metadata.id: " + metadata.get("id").getAsString());
    assertEquals("Success", metadata.get("status").getAsString());
    assertEquals("google_lens", results.getAsJsonObject("search_parameters").get("engine").getAsString());
  }
}
