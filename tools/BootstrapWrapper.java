import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

// Download only the official pinned Gradle wrapper, and verify it before execution.
class BootstrapWrapper {
    static final String HASH = "cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8";
    static boolean valid(Path path) throws Exception {
        return Files.isRegularFile(path) && HASH.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
    }
    public static void main(String[] args) throws Exception {
        Path target = Path.of(args[0]);
        if (valid(target)) return;
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), "wrapper-", ".tmp");
        try {
            var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).followRedirects(HttpClient.Redirect.NORMAL).build();
            var request = HttpRequest.newBuilder(URI.create("https://raw.githubusercontent.com/gradle/gradle/v8.8.0/gradle/wrapper/gradle-wrapper.jar")).timeout(Duration.ofSeconds(60)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofFile(tmp));
            if (response.statusCode() != 200 || !valid(tmp)) throw new IllegalStateException("Gradle wrapper download failed SHA-256 verification");
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
}
