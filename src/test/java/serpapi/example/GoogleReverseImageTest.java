package serpapi.example;
import serpapi.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Test main class
 */
public class GoogleReverseImageTest {

  @Test
  public void search() throws SerpApiException {
    // skip test if no api_key provided
    if(System.getenv("SERPAPI_KEY") == null)
      return;

    // setup serpapi client
    Map<String, String> auth = new HashMap<>();
    auth.put("api_key", System.getenv("SERPAPI_KEY"));
    SerpApi client = new SerpApi(auth);

    // run search
    Map<String, String> parameter = new HashMap<>();
    parameter.put("engine", "google_reverse_image");
    parameter.put("image_url", "https://i.imgur.com/5bGzZi7.jpg");
    JsonObject results = client.search(parameter);
    assertNotNull(results);
    assertTrue("image_results missing or empty, keys: " + results.keySet(),
        results.has("image_results") && results.getAsJsonArray("image_results").size() > 0);
  }

}