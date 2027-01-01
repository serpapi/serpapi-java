# Contributing

## Key Goals

- Brand centric instead of search engine based
    -  No hard-coded logic per search engine
- Simple HTTP client (lightweight, reduced dependency)
    - No magic default values
    - Thread safe
- Easy extension
- Defensive code style (raise a custom exception)
- TDD - Test driven development
- Best API coding practice per platform
- KISS principles

## Code Quality Expectations


We use JUnit, GitHub Actions (see workflow), and Gradle.

Run the full test suite locally (integration tests call the live API when a key is present):

```bash
export SERPAPI_KEY='your_key'   # optional: without it, every test that calls the live API is skipped
./gradlew test
```

CI has no key on pull requests from forks, because GitHub does not share secrets with them, so it skips the live tests there.
Before merging one, run the tests locally with a key.

README.md is maintained by hand. When you change an example under `src/test/java/serpapi/example/`, update its snippet in README.md too.

How to build from source
Clone the repository:

```bash
git clone https://github.com/serpapi/serpapi-java.git
cd serpapi-java
```

Build (use the wrapper):

```bash
./gradlew build
```

The main library JAR is under build/libs/ (`serpapi-<version>.jar`, where `<version>` is the `version` in gradle.properties). Copy it into your project’s lib/ directory if you are not using Maven/Gradle dependency resolution.

## Releasing

The library version lives only in `gradle.properties` (`version=…`); `build.gradle` and `demo/build.gradle` read it from there.
To release, change it there, then update every install snippet in `README.md` (Gradle, Maven and the migration example).
`./gradlew checkVersionReferences` (run in CI and by `make release`) fails if any snippet still names another version.
