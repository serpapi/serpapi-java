package serpapi;

import static org.junit.Assume.assumeTrue;

/**
 * Guard for the tests that call serpapi.com.
 */
public final class LiveTest {

  private LiveTest() {
  }

  /**
   * Skip the calling test when SERPAPI_KEY is unset or blank.
   *
   * On a pull request from a fork, GitHub Actions sets it to an empty string,
   * because forks cannot read the repository secrets.
   */
  public static void assumeApiKey() {
    String apiKey = System.getenv("SERPAPI_KEY");
    assumeTrue("SERPAPI_KEY is not set", apiKey != null && !apiKey.isBlank());
  }
}
