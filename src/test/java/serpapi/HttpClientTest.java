package serpapi;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Test the shared request path of SerpApiHttp: the User-Agent header, the
 * error raised on a non-2xx response, and the handling of HTTP 200 bodies
 * that are not a JSON object, for searches (GET) and uploads (multipart POST).
 *
 * Offline: every request goes to a local HTTP server.
 */
public class HttpClientTest {

  private static final String KEY = "SECRET-KEY-123";

  private HttpServer server;
  private String originalBackend;
  private volatile int status;
  private volatile String reply;
  private volatile String userAgent;
  private volatile String requestPath;

  @Before
  public void startServer() throws Exception {
    status = 200;
    reply = "{}";
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/", exchange -> {
      userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
      requestPath = exchange.getRequestURI().getPath();
      exchange.getRequestBody().readAllBytes();
      byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
      if (bytes.length > 0) {
        exchange.getResponseBody().write(bytes);
      }
      exchange.close();
    });
    server.start();
    originalBackend = SerpApiHttp.BACKEND;
    SerpApiHttp.BACKEND = "http://localhost:" + server.getAddress().getPort();
  }

  @After
  public void stopServer() {
    SerpApiHttp.BACKEND = originalBackend;
    server.stop(0);
  }

  private static SerpApi client() {
    Map<String, String> defaults = new HashMap<>();
    defaults.put("api_key", KEY);
    defaults.put("engine", "google");
    return new SerpApi(defaults);
  }

  private interface Call {
    void run() throws Exception;
  }

  private static String errorMessage(Call call) throws Exception {
    try {
      call.run();
    } catch (SerpApiException e) {
      assertFalse("the API key must never be in an error: " + e.getMessage(), e.getMessage().contains(KEY));
      return e.getMessage();
    }
    fail("expected SerpApiException");
    return null;
  }

  @Test
  public void userAgentFormat() {
    String expected = "serpapi-java/" + SerpApiHttp.VERSION + " java/" + System.getProperty("java.version")
        + " (" + System.getProperty("os.name") + "; " + System.getProperty("os.arch") + ")";
    assertEquals(expected, SerpApiHttp.userAgent());
    assertTrue(SerpApiHttp.userAgent().matches("serpapi-java/\\d+\\.\\d+\\.\\d+ java/\\S+ \\(.+; .+\\)"));
  }

  @Test
  public void searchSendsUserAgent() throws Exception {
    client().search(new HashMap<>());
    assertEquals(SerpApiHttp.userAgent(), userAgent);
  }

  @Test
  public void uploadSendsUserAgent() throws Exception {
    reply = "{\"image_id\":\"local\"}";
    client().uploadImage(new byte[] {1});
    assertEquals(SerpApiHttp.userAgent(), userAgent);
  }

  @Test
  @SuppressWarnings("deprecation")
  public void deprecatedGetStillUsesThePathField() throws Exception {
    SerpApiHttp http = new SerpApiHttp("/account.json");
    http.get(new HashMap<>());
    assertEquals("/account.json", requestPath);

    http.path = "/locations.json";
    http.get(new HashMap<>());
    assertEquals("/locations.json", requestPath);
  }

  @Test
  public void searchErrorCarriesStatusAndRedactedUrl() throws Exception {
    status = 401;
    reply = "{\"error\":\"Invalid API key.\"}";
    String message = errorMessage(() -> client().search(new HashMap<>()));

    assertTrue(message, message.startsWith("Invalid API key. (HTTP 401 from GET " + SerpApiHttp.BACKEND + "/search?"));
    assertTrue(message, message.contains("api_key=REDACTED"));
    assertTrue(message, message.contains("engine=google"));
  }

  @Test
  public void searchErrorWithoutJsonShowsBodySnippet() throws Exception {
    status = 503;
    reply = "<html>Service Unavailable</html>";
    String message = errorMessage(() -> client().html(new HashMap<>()));

    assertTrue(message, message.startsWith(
        "invalid response format: <html>Service Unavailable</html> (HTTP 503 from GET "));
    assertTrue(message, message.contains("api_key=REDACTED"));
  }

  @Test
  public void uploadErrorCarriesStatusAndUrl() throws Exception {
    status = 400;
    reply = "{\"error\":\"Unsupported image format.\"}";
    String message = errorMessage(() -> client().uploadImage(new byte[] {1}));

    assertEquals("Unsupported image format. (HTTP 400 from POST " + SerpApiHttp.BACKEND + "/image)", message);
  }

  @Test
  public void non2xxStatusesRaiseAnd2xxDoNot() throws Exception {
    status = 201;
    reply = "{\"search_metadata\":{}}";
    assertTrue(client().search(new HashMap<>()).has("search_metadata"));

    status = 302;
    String message = errorMessage(() -> client().search(new HashMap<>()));
    assertTrue(message, message.contains("(HTTP 302 from GET "));
  }

  @Test
  public void searchRejectsHttp200BodiesThatAreNotAJsonObject() throws Exception {
    assertInvalidResponse(() -> client().search(new HashMap<>()));
  }

  @Test
  public void uploadRejectsHttp200BodiesThatAreNotAJsonObject() throws Exception {
    assertInvalidResponse(() -> client().uploadImage(new byte[] {1}));
  }

  @Test
  public void locationRejectsHttp200BodiesThatAreNotAJsonArray() throws Exception {
    Map<String, String> parameter = new HashMap<>();
    parameter.put("q", "Austin");
    for (String body : new String[] {"<html>maintenance</html>", "", "{\"locations\":[]}"}) {
      reply = body;
      String message = errorMessage(() -> client().location(parameter));
      assertTrue(message, message.startsWith("invalid response format: "));
    }
  }

  private void assertInvalidResponse(Call call) throws Exception {
    reply = "<html>maintenance</html>";
    assertEquals("invalid response format: <html>maintenance</html>", errorMessage(call));
    reply = "";
    assertEquals("invalid response format: <empty body>", errorMessage(call));
    reply = "[1,2]";
    assertEquals("invalid response format: [1,2]", errorMessage(call));
    reply = "null";
    assertEquals("invalid response format: null", errorMessage(call));
    reply = "\"just a string\"";
    assertEquals("invalid response format: \"just a string\"", errorMessage(call));
  }

  @Test
  public void redactHidesEveryApiKeyValue() {
    assertEquals("https://serpapi.com/search?api_key=REDACTED&q=coffee",
        SerpApiHttp.redact("https://serpapi.com/search?api_key=secret&q=coffee"));
    assertEquals("https://serpapi.com/search?q=coffee&api_key=REDACTED",
        SerpApiHttp.redact("https://serpapi.com/search?q=coffee&api_key=a%2Bb%3D"));
    assertEquals("https://serpapi.com/search?api_key=REDACTED&api_key=REDACTED",
        SerpApiHttp.redact("https://serpapi.com/search?api_key=one&api_key=two"));
    assertEquals("https://serpapi.com/search?my_api_key=kept",
        SerpApiHttp.redact("https://serpapi.com/search?my_api_key=kept"));
    assertEquals("https://serpapi.com/image", SerpApiHttp.redact("https://serpapi.com/image"));
  }

  @Test
  public void snippetTruncatesLongBodies() {
    assertEquals("<empty body>", SerpApiHttp.snippet(null));
    assertEquals("<empty body>", SerpApiHttp.snippet(""));
    String exact = "x".repeat(200);
    assertEquals(exact, SerpApiHttp.snippet(exact));
    assertEquals("x".repeat(200) + "...", SerpApiHttp.snippet("x".repeat(5000)));
  }
}
