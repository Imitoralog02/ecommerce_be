import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local integration helper: hold the first successful reservation response past the order lease. */
public class LeaseProxy {
    public static void main(String[] args) throws Exception {
        int listenPort = Integer.parseInt(args[0]);
        int catalogPort = Integer.parseInt(args[1]);
        long delayMs = Long.parseLong(args[2]);
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        AtomicBoolean delayed = new AtomicBoolean();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", listenPort), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> forward(exchange, client, catalogPort, delayMs, delayed));
        server.start();
        System.out.println("LEASE_PROXY_READY port=" + listenPort);
    }

    private static void forward(HttpExchange exchange, HttpClient client, int catalogPort,
                                long delayMs, AtomicBoolean delayed) {
        try (exchange) {
            if (exchange.getRequestURI().getPath().equals("/health")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            byte[] requestBody = exchange.getRequestBody().readAllBytes();
            URI target = URI.create("http://127.0.0.1:" + catalogPort + exchange.getRequestURI());
            HttpRequest.Builder request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(25))
                    .method(exchange.getRequestMethod(), requestBody.length == 0
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(requestBody));
            for (String header : new String[]{"X-Internal-Api-Key", "Content-Type"}) {
                String value = exchange.getRequestHeaders().getFirst(header);
                if (value != null) request.header(header, value);
            }
            HttpResponse<byte[]> response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            String path = exchange.getRequestURI().getPath();
            boolean reservation = exchange.getRequestMethod().equals("POST")
                    && path.matches("/internal/inventory/reservations/ord_[a-f0-9]{64}");
            if (reservation && response.statusCode() == 204) {
                if (delayed.compareAndSet(false, true)) {
                    System.out.println("LEASE_PROXY_FIRST_RESERVED " + path);
                    Thread.sleep(delayMs);
                    System.out.println("LEASE_PROXY_FIRST_RESPONSE " + path);
                } else {
                    System.out.println("LEASE_PROXY_REPLAY_RESPONSE " + path);
                }
            }
            String contentType = response.headers().firstValue("content-type").orElse(null);
            if (contentType != null) exchange.getResponseHeaders().set("Content-Type", contentType);
            byte[] body = response.body();
            exchange.sendResponseHeaders(response.statusCode(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) exchange.getResponseBody().write(body);
        } catch (Exception error) {
            System.err.println("LEASE_PROXY_ERROR " + error);
            try {
                exchange.sendResponseHeaders(503, -1);
            } catch (Exception ignored) {
                // The caller may have disconnected while the response was delayed.
            }
        }
    }
}
