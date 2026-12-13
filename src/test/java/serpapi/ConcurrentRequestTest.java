package serpapi;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Test that concurrent requests to different endpoints on a shared SerpApi
 * instance each reach their own endpoint.
 */
public class ConcurrentRequestTest {

  /**
   * Stubbed HTTP client that holds every request until all of them have
   * started, so the calls are guaranteed to overlap. Returns the path it was
   * asked for, so the caller can check it.
   */
  private static class OverlappingHttp extends SerpApiHttp {
    private final CountDownLatch started;

    OverlappingHttp(int requests) {
      super("/search");
      this.started = new CountDownLatch(requests);
    }

    @Override
    public String get(String path, Map<String, String> parameter) throws SerpApiException {
      started.countDown();
      try {
        assertTrue(started.await(5, TimeUnit.SECONDS));
      } catch (InterruptedException e) {
        throw new SerpApiException(e);
      }
      return path;
    }
  }

  @Test
  public void concurrentRequestsKeepTheirOwnPath() throws Exception {
    String[] paths = {"/search", "/locations.json", "/account.json"};
    int requests = 30;
    SerpApi serpapi = new SerpApi(new HashMap<>());
    serpapi.client = new OverlappingHttp(requests);

    ExecutorService pool = Executors.newFixedThreadPool(requests);
    try {
      List<Future<String>> results = new ArrayList<>();
      for (int i = 0; i < requests; i++) {
        final String path = paths[i % paths.length];
        Callable<String> call = () -> serpapi.get(path, "json", new HashMap<>());
        results.add(pool.submit(call));
      }
      for (int i = 0; i < requests; i++) {
        assertEquals(paths[i % paths.length], results.get(i).get(10, TimeUnit.SECONDS));
      }
    } finally {
      pool.shutdownNow();
    }
  }
}
