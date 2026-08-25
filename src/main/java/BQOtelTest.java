// import com.google.api.client.http.HttpTransport;
// import com.google.api.client.http.LowLevelHttpRequest;
// import com.google.api.client.http.LowLevelHttpResponse;
// import com.google.api.client.http.javanet.NetHttpTransport;
// import com.google.api.client.json.Json;
// import com.google.api.client.testing.http.MockLowLevelHttpRequest;
// import com.google.api.client.testing.http.MockLowLevelHttpResponse;
// import com.google.api.gax.retrying.RetrySettings;
// import com.google.auth.http.HttpTransportFactory;
// import com.google.auth.oauth2.GoogleCredentials;
// import com.google.cloud.ServiceOptions;
// import com.google.cloud.bigquery.BigQuery;
// import com.google.cloud.bigquery.BigQueryException;
// import com.google.cloud.bigquery.BigQueryOptions;
// import com.google.cloud.bigquery.FieldValueList;
// import com.google.cloud.bigquery.Job;
// import com.google.cloud.bigquery.JobId;
// import com.google.cloud.bigquery.JobInfo;
// import com.google.cloud.bigquery.QueryJobConfiguration;
// import com.google.cloud.bigquery.TableResult;
// import com.google.cloud.http.HttpTransportOptions;
// import io.opentelemetry.api.common.Attributes;
// import io.opentelemetry.api.trace.Tracer;
// import io.opentelemetry.exporter.logging.LoggingSpanExporter;
// import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
// import io.opentelemetry.sdk.OpenTelemetrySdk;
// import io.opentelemetry.sdk.resources.Resource;
// import io.opentelemetry.sdk.trace.SdkTracerProvider;
// import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
// import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
// import io.opentelemetry.sdk.trace.samplers.Sampler;
// import java.io.IOException;
// import java.time.Duration;
// import java.util.Collections;
// import java.util.UUID;
// import java.util.concurrent.atomic.AtomicInteger;
// import java.util.logging.ConsoleHandler;
// import java.util.logging.Handler;
// import java.util.logging.Level;
// import java.util.logging.Logger;
// import java.util.logging.SimpleFormatter;
//
// public class QueryRetrySample {
//
//  private static final String TELEMETRY_ENDPOINT = "https://telemetry.googleapis.com/v1/traces";
//
//  public static void main(String[] args) throws IOException, InterruptedException {
//    // 1. Configure Java Util Logging (JUL) to output FINEST retry logs to console
//    configureLogging();
//
//    // 2. Obtain Application Default Credentials (ADC) and project ID
//    GoogleCredentials credentials =
//        GoogleCredentials.getApplicationDefault()
//            .createScoped(
//                Collections.singletonList("https://www.googleapis.com/auth/cloud-platform"));
//    credentials.refreshIfExpired();
//    String token = credentials.getAccessToken().getTokenValue();
//
//    String projectId = ServiceOptions.getDefaultProjectId();
//    if (projectId == null || projectId.isEmpty()) {
//      projectId = System.getenv("GOOGLE_CLOUD_PROJECT");
//    }
//
//    // 3. Configure OTLP HTTP Span Exporter targeting Google Cloud Trace
//    OtlpHttpSpanExporter otlpExporter =
//        OtlpHttpSpanExporter.builder()
//            .setEndpoint(TELEMETRY_ENDPOINT)
//            .addHeader("Authorization", "Bearer " + token)
//            .addHeader("x-goog-user-project", projectId)
//            .build();
//
//    // 4. Set Resource attributes to associate spans with your GCP Project in Cloud Trace
//    Resource resource =
//        Resource.getDefault()
//            .merge(
//                Resource.create(
//                    Attributes.builder()
//                        .put("gcp.project_id", projectId)
//                        .put("service.name", "bigquery-retry-sample")
//                        .build()));
//
//    // 5. Build OpenTelemetry SDK with both OTLP HTTP (Cloud Trace) and Logging exporters
//    SdkTracerProvider tracerProvider =
//        SdkTracerProvider.builder()
//            .addSpanProcessor(BatchSpanProcessor.builder(otlpExporter).build())
//            .addSpanProcessor(SimpleSpanProcessor.builder(LoggingSpanExporter.create()).build())
//            .setResource(resource)
//            .setSampler(Sampler.alwaysOn())
//            .build();
//
//    OpenTelemetrySdk otel = OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build();
//
//    try {
//      Tracer tracer = otel.getTracer("bigquery-retry-tracer");
//
//      // 6. Initialize BigQuery client with 2 simulated transient HTTP 503 failures
//      int simulatedFailures = 2;
//      BigQuery bigquery = createBigQueryClient(tracer, credentials, projectId, simulatedFailures);
//
//      // 7. Query a BigQuery public dataset
//      String query =
//          "SELECT corpus, count(*) AS corpus_count "
//              + "FROM `bigquery-public-data.samples.shakespeare` "
//              + "GROUP BY corpus "
//              + "ORDER BY corpus_count DESC "
//              + "LIMIT 5;";
//
//      executeQuery(bigquery, query);
//    } finally {
//      // 8. Flush and close the SDK to ensure all batched spans reach Cloud Trace
//      tracerProvider.forceFlush();
//      otel.close();
//    }
//  }
//
//  public static BigQuery createBigQueryClient(
//      Tracer tracer, GoogleCredentials credentials, String projectId, int simulatedFailures) {
//
//    // Configure retry settings with 4 max attempts and exponential backoff
//    RetrySettings retrySettings =
//        RetrySettings.newBuilder()
//            .setMaxAttempts(4)
//            .setInitialRetryDelayDuration(Duration.ofMillis(500))
//            .setRetryDelayMultiplier(1.5)
//            .setMaxRetryDelayDuration(Duration.ofSeconds(2))
//            .setTotalTimeoutDuration(Duration.ofSeconds(20))
//            .build();
//
//    // Intercept HTTP transport to return HTTP 503 for the first N attempts
//    HttpTransportFactory transportFactory = new TransientErrorTransportFactory(simulatedFailures);
//
//    HttpTransportOptions transportOptions =
//        HttpTransportOptions.newBuilder()
//            .setHttpTransportFactory(transportFactory)
//            .setConnectTimeout(5000)
//            .setReadTimeout(10000)
//            .build();
//
//    BigQueryOptions.Builder optionsBuilder =
//        BigQueryOptions.newBuilder()
//            .setCredentials(credentials)
//            .setRetrySettings(retrySettings)
//            .setTransportOptions(transportOptions)
//            .setEnableOpenTelemetryTracing(true)
//            .setOpenTelemetryTracer(tracer);
//
//    if (projectId != null && !projectId.isEmpty()) {
//      optionsBuilder.setProjectId(projectId);
//    }
//
//    return optionsBuilder.build().getService();
//  }
//
//  public static void executeQuery(BigQuery bigquery, String query) throws InterruptedException {
//    System.out.println("\n--- Executing query on public dataset ---");
//    System.out.println("Query: " + query + "\n");
//
//    try {
//      QueryJobConfiguration queryConfig = QueryJobConfiguration.newBuilder(query).build();
//      String jobId = UUID.randomUUID().toString();
//      String projectId = bigquery.getOptions().getProjectId();
//      JobId jobInfo = projectId != null ? JobId.of(projectId, jobId) : JobId.of(jobId);
//
//      // Create and wait for the job
//      Job job = bigquery.create(JobInfo.of(jobInfo, queryConfig));
//      job = job.waitFor();
//
//      if (job == null) {
//        System.out.println("Job no longer exists.");
//        return;
//      }
//
//      if (job.getStatus().getError() != null) {
//        System.out.println("Job failed with error: " + job.getStatus().getError());
//      } else {
//        TableResult result = job.getQueryResults();
//        System.out.println("\nQuery Results (succeeded on Attempt #3 after 2 retries):");
//        for (FieldValueList row : result.iterateAll()) {
//          System.out.printf(
//              "corpus: %s, count: %d%n",
//              row.get("corpus").getStringValue(), row.get("corpus_count").getLongValue());
//        }
//      }
//    } catch (BigQueryException e) {
//      System.out.println(
//          "\nCaught expected BigQueryException after retry attempts: " + e.getMessage());
//    }
//  }
//
//  /** Factory providing a NetHttpTransport subclass that simulates transient HTTP 503 errors. */
//  static class TransientErrorTransportFactory implements HttpTransportFactory {
//    private final HttpTransport transport;
//
//    public TransientErrorTransportFactory(int maxFailures) {
//      this.transport = new TransientErrorTransport(maxFailures);
//    }
//
//    @Override
//    public HttpTransport create() {
//      return transport;
//    }
//  }
//
//  /**
//   * Extends NetHttpTransport to directly override protected buildRequest and delegate to
//   * super.buildRequest() when attempts succeed.
//   */
//  static class TransientErrorTransport extends NetHttpTransport {
//    private final int maxFailures;
//    private final AtomicInteger attemptCount = new AtomicInteger(0);
//
//    public TransientErrorTransport(int maxFailures) {
//      this.maxFailures = maxFailures;
//    }
//
//    @Override
//    protected LowLevelHttpRequest buildRequest(String method, String url) throws IOException {
//      int attempt = attemptCount.incrementAndGet();
//      if (attempt <= maxFailures) {
//        System.out.printf(
//            "[Transport Injector] Attempt #%d -> Returning simulated transient HTTP 503
// (rateLimitExceeded)%n",
//            attempt);
//        return new MockLowLevelHttpRequest() {
//          @Override
//          public LowLevelHttpResponse execute() {
//            MockLowLevelHttpResponse response = new MockLowLevelHttpResponse();
//            response.setStatusCode(503);
//            response.setContentType(Json.MEDIA_TYPE);
//            response.setContent(
//                "{\"error\": {\"code\": 503, \"message\": \"Exceeded rate limits (simulated
// transient error)\"}}");
//            return response;
//          }
//        };
//      }
//      System.out.printf(
//          "[Transport Injector] Attempt #%d -> Forwarding to live BigQuery endpoint%n", attempt);
//      return super.buildRequest(method, url);
//    }
//  }
//
//  public static void configureLogging() {
//    Logger rootLogger = Logger.getLogger("");
//    rootLogger.setLevel(Level.ALL);
//
//    // Remove existing handlers to avoid duplicates and ensure a clean ALL level handler
//    for (Handler handler : rootLogger.getHandlers()) {
//      rootLogger.removeHandler(handler);
//    }
//
//    ConsoleHandler consoleHandler = new ConsoleHandler();
//    consoleHandler.setLevel(Level.ALL);
//    consoleHandler.setFormatter(new SimpleFormatter());
//    rootLogger.addHandler(consoleHandler);
//
//    // Enable FINEST logging on BigQuery and GAX retry packages
//    Logger.getLogger("com.google.cloud.bigquery").setLevel(Level.FINEST);
//    Logger.getLogger("com.google.api.gax").setLevel(Level.FINEST);
//    Logger.getLogger(LoggingSpanExporter.class.getName()).setLevel(Level.ALL);
//  }
// }
