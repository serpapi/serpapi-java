package serpapi;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * Test that concurrent calls on a shared SerpApi instance each reach their own
 * endpoint, by running them against a local HTTP server and checking the path
 * every request actually arrived on.
 *
 * Every call carries an "expect" parameter naming the endpoint the caller asked
 * for, so the handler can compare it against the request path. This test needs
 * no API key and never contacts serpapi.com.
 */
public class PathRoutingTest {

  private static final int THREADS = 12;
  private static final int CALLS_PER_THREAD = 150;

  private HttpServer server;
  private ExecutorService serverPool;
  private String originalBackend;

  private final AtomicInteger received = new AtomicInteger();
  private final AtomicInteger misrouted = new AtomicInteger();
  private final AtomicInteger callerErrors = new AtomicInteger();
  private final AtomicReference<Throwable> firstCallerError = new AtomicReference<>();

  @Before
  public void startLocalBackend() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    serverPool = Executors.newFixedThreadPool(16);
    server.setExecutor(serverPool);
    server.createContext("/", this::handle);
    server.start();

    originalBackend = SerpApiHttp.BACKEND;
    SerpApiHttp.BACKEND = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @After
  public void stopLocalBackend() {
    SerpApiHttp.BACKEND = originalBackend;
    if (server != null) {
      server.stop(0);
    }
    if (serverPool != null) {
      serverPool.shutdownNow();
    }
  }

  /**
   * Compare the endpoint the caller asked for against the one the request
   * arrived on, then reply with the shape the real backend uses for that path.
   */
  private void handle(HttpExchange exchange) throws java.io.IOException {
    String actualPath = exchange.getRequestURI().getPath();
    String expectedPath = queryParameter(exchange.getRequestURI().getRawQuery(), "expect");

    received.incrementAndGet();
    if (expectedPath != null && !expectedPath.equals(actualPath)) {
      misrouted.incrementAndGet();
    }

    // The Location API answers with an array, the other endpoints with an object.
    byte[] body = ("/locations.json".equals(actualPath) ? "[]" : "{}")
        .getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, body.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(body);
    }
  }

  @Test
  public void concurrentCallsReachTheirOwnEndpoint() throws Exception {
    Map<String, String> defaultParameter = new HashMap<String, String>();
    defaultParameter.put("api_key", "not-a-real-key");
    defaultParameter.put("engine", "google");

    // One shared instance, as a user holding a single client would have.
    final SerpApi serpapi = new SerpApi(defaultParameter);

    final CountDownLatch ready = new CountDownLatch(THREADS);
    final CountDownLatch start = new CountDownLatch(1);
    final CountDownLatch finished = new CountDownLatch(THREADS);

    for (int t = 0; t < THREADS; t++) {
      final int endpoint = t % 3;
      new Thread(new Runnable() {
        public void run() {
          try {
            ready.countDown();
            start.await();
            for (int i = 0; i < CALLS_PER_THREAD; i++) {
              call(serpapi, endpoint);
            }
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          } finally {
            finished.countDown();
          }
        }
      }, "path-routing-caller-" + t).start();
    }

    assertTrue("caller threads did not start", ready.await(10, TimeUnit.SECONDS));
    start.countDown();
    assertTrue("caller threads did not finish in time", finished.await(60, TimeUnit.SECONDS));

    assertEquals("requests reached the wrong endpoint", 0, misrouted.get());
    // A misrouted call also fails client side, because the response has the
    // shape of the wrong endpoint. Nothing should have failed here.
    if (firstCallerError.get() != null) {
      throw new AssertionError(callerErrors.get() + " calls failed client side", firstCallerError.get());
    }
    assertEquals("every call should reach the server", THREADS * CALLS_PER_THREAD, received.get());
  }

  /**
   * Issue one call, tagged with the endpoint it is meant to reach.
   */
  private void call(SerpApi serpapi, int endpoint) {
    Map<String, String> parameter = new HashMap<String, String>();
    try {
      switch (endpoint) {
        case 0:
          parameter.put("q", "coffee");
          parameter.put("expect", "/search");
          serpapi.search(parameter);
          break;
        case 1:
          parameter.put("q", "Austin, TX");
          parameter.put("limit", "3");
          parameter.put("expect", "/locations.json");
          serpapi.location(parameter);
          break;
        default:
          parameter.put("expect", "/account.json");
          serpapi.account(parameter);
          break;
      }
    } catch (Throwable e) {
      callerErrors.incrementAndGet();
      firstCallerError.compareAndSet(null, e);
    }
  }

  /**
   * Read a single parameter out of a raw query string.
   */
  private static String queryParameter(String rawQuery, String key) {
    if (rawQuery == null) {
      return null;
    }
    for (String pair : rawQuery.split("&")) {
      int separator = pair.indexOf('=');
      if (separator > 0 && pair.substring(0, separator).equals(key)) {
        return URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
      }
    }
    return null;
  }
}
