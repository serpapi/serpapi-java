## Changelog
**1.3.0** (unreleased) — Add `uploadImage` for the [Image API](https://serpapi.com/image-api): upload a file, `byte[]` or `InputStream` (keeping its filename) and pass the returned `image_id` to engines such as `google_lens`

Behavior changes (searches included):
- Every request sends `User-Agent: serpapi-java/<version> java/<java version> (<os>; <arch>)` instead of the JDK default `Java-http-client/<java version>`.
- An error for a non-2xx response now ends with the HTTP status, method and URL, with the `api_key` value replaced by `REDACTED`, for example `Invalid API key. (HTTP 401 from GET https://serpapi.com/search?api_key=REDACTED&engine=google)`. The server's `error` message still comes first, so code that matches the start of `getMessage()` keeps working; an exact `equals` comparison does not. Any 2xx status now counts as success, not only 200.
- An HTTP 200 response whose body is empty, not JSON, or not of the expected shape (an object, or an array for `location`) raises `SerpApiException("invalid response format: …")` instead of a `NullPointerException`, `JsonSyntaxException` or `IllegalStateException`. The body in that message is cut to 200 characters.
- Concurrent requests on one shared `SerpApi` instance no longer overwrite each other's endpoint: the path is passed per call, so `client.path` keeps its constructor value instead of showing the last endpoint used.

Breaking changes:
- `SerpApi` now calls `SerpApiHttp.get(String path, Map)`. A subclass of `SerpApiHttp` that overrides only `get(Map)` is no longer called; override `get(String path, Map)` instead. `get(Map)` and the `path` field it reads still work when used directly, but both are deprecated.

**1.2.0** (latest) — Add markdown support, improve error handling if corrupt data received

**1.1.0** — Java 21, Gradle 8.x; ongoing API and example updates

**1.0.0** — Revisit API naming and align the client with serpapi.com
