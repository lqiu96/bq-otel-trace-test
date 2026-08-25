//import com.google.api.client.http.HttpResponseException;
//import com.google.api.client.http.HttpTransport;
//import com.google.api.client.http.LowLevelHttpRequest;
//import com.google.api.client.http.LowLevelHttpResponse;
//import com.google.api.client.http.javanet.NetHttpTransport;
//import com.google.api.client.json.Json;
//import com.google.api.client.testing.http.MockLowLevelHttpRequest;
//import com.google.api.client.testing.http.MockLowLevelHttpResponse;
//import com.google.api.gax.retrying.BasicResultRetryAlgorithm;
//import com.google.api.gax.retrying.ResultRetryAlgorithm;
//import com.google.api.gax.retrying.RetrySettings;
//import com.google.api.gax.retrying.TimedAttemptSettings;
//import com.google.api.gax.tracing.ApiTracer;
//import com.google.api.gax.tracing.ApiTracerFactory;
//import com.google.api.gax.tracing.BaseApiTracer;
//import com.google.api.gax.tracing.SpanName;
//import com.google.auth.http.HttpTransportFactory;
//import com.google.auth.oauth2.GoogleCredentials;
//import com.google.cloud.ServiceOptions;
//import com.google.cloud.bigquery.BigQuery;
//import com.google.cloud.bigquery.BigQueryException;
//import com.google.cloud.bigquery.BigQueryOptions;
//import com.google.cloud.bigquery.FieldValueList;
//import com.google.cloud.bigquery.Job;
//import com.google.cloud.bigquery.JobId;
//import com.google.cloud.bigquery.JobInfo;
//import com.google.cloud.bigquery.QueryJobConfiguration;
//import com.google.cloud.bigquery.TableResult;
//import com.google.cloud.http.HttpTransportOptions;
//import java.io.IOException;
//import java.util.Collections;
//import java.util.UUID;
//import java.util.concurrent.atomic.AtomicInteger;
//import java.util.logging.ConsoleHandler;
//import java.util.logging.Handler;
//import java.util.logging.Level;
//import java.util.logging.Logger;
//import java.util.logging.SimpleFormatter;
//import org.threeten.bp.Duration;
//
//public class ApiTracerTest {
//
//  public static void main(String[] args) throws Exception {
//    System.out.println("=================================================================");
//    System.out.println("Starting ApiTracerTest: GAX Retry Framework (5xx & 429 Only)");
//    System.out.println("=================================================================\n");
//
//    // 1. Configure Java Util Logging (JUL) to output GAX & BigQuery FINEST retry logs
//    configureLogging();
//
//    // 2. Initialize Custom ApiTracer to track attempts and log retries
//    RetryLoggingTracer customTracer = new RetryLoggingTracer("BigQueryQueryOperation");
//    RetryLoggingTracerFactory tracerFactory = new RetryLoggingTracerFactory(customTracer);
//
//    // 3. Obtain Credentials and Project ID
//    GoogleCredentials credentials = null;
//    try {
//      credentials =
//          GoogleCredentials.getApplicationDefault()
//              .createScoped(
//                  Collections.singletonList("https://www.googleapis.com/auth/cloud-platform"));
//    } catch (Exception e) {
//      System.out.println(
//          "ADC not available, proceeding with unauthenticated / mock mode: " + e.getMessage());
//    }
//
//    String projectId = ServiceOptions.getDefaultProjectId();
//    if (projectId == null || projectId.isEmpty()) {
//      projectId = System.getenv("GOOGLE_CLOUD_PROJECT");
//    }
//    if (projectId == null || projectId.isEmpty()) {
//      projectId = "test-project";
//    }
//
//    // 4. Configure BigQuery client with 2 simulated transient HTTP 503 errors
//    int simulatedFailures = 2;
//    BigQuery bigquery =
//        createBigQueryClient(
//            customTracer, tracerFactory, credentials, projectId, simulatedFailures);
//
//    // 5. Query a public dataset (Shakespeare word frequencies)
//    String query =
//        "SELECT corpus, count(*) AS corpus_count "
//            + "FROM `bigquery-public-data.samples.shakespeare` "
//            + "GROUP BY corpus "
//            + "ORDER BY corpus_count DESC "
//            + "LIMIT 5;";
//
//    executeQuery(bigquery, projectId, query, customTracer);
//  }
//
//  public static BigQuery createBigQueryClient(
//      RetryLoggingTracer tracer,
//      ApiTracerFactory tracerFactory,
//      GoogleCredentials credentials,
//      String projectId,
//      int simulatedFailures) {
//
//    // Configure GAX RetrySettings
//    RetrySettings retrySettings =
//        RetrySettings.newBuilder()
//            .setMaxAttempts(5)
//            .setInitialRetryDelay(Duration.ofMillis(500))
//            .setRetryDelayMultiplier(1.5)
//            .setMaxRetryDelay(Duration.ofSeconds(3))
//            .setTotalTimeout(Duration.ofSeconds(30))
//            .build();
//
//    // Transport with simulated transient failures
//    HttpTransportFactory transportFactory = new TransientErrorTransportFactory(simulatedFailures);
//
//    HttpTransportOptions transportOptions =
//        HttpTransportOptions.newBuilder()
//            .setHttpTransportFactory(transportFactory)
//            .setConnectTimeout(10000)
//            .setReadTimeout(30000)
//            .build();
//
//    // Configure ResultRetryAlgorithm to log every attempt and only retry on 5xx and 429 status
//    // codes
//    ResultRetryAlgorithm<?> retryAlgorithm =
//        new BasicResultRetryAlgorithm<Object>() {
//          @Override
//          public TimedAttemptSettings createNextAttempt(
//              Throwable prevThrowable, Object prevResponse, TimedAttemptSettings prevSettings) {
//            if (prevSettings != null) {
//              int attempt = prevSettings.getAttemptCount() + 1;
//              long delayMs = prevSettings.getRetryDelayDuration().toMillis();
//              System.out.printf(
//                  "[RETRY-ALGORITHM-HOOK] Attempt #%d failed. Backing off for %d ms before next attempt.%n",
//                  attempt, delayMs);
//            }
//            return null; // GAX will use standard exponential backoff delay from RetrySettings
//          }
//
//          @Override
//          public boolean shouldRetry(Throwable throwable, Object response) {
//            if (throwable instanceof HttpResponseException) {
//              int code = ((HttpResponseException) throwable).getStatusCode();
//              return (code >= 500 && code <= 599) || code == 429;
//            }
//            if (throwable instanceof BigQueryException) {
//              int code = ((BigQueryException) throwable).getCode();
//              return (code >= 500 && code <= 599) || code == 429;
//            }
//            return false;
//          }
//        };
//
//    BigQueryOptions.Builder optionsBuilder =
//        BigQueryOptions.newBuilder()
//            .setProjectId(projectId)
//            .setRetrySettings(retrySettings)
//            .setResultRetryAlgorithm(retryAlgorithm)
//            .setApiTracerFactory(tracerFactory)
//            .setTransportOptions(transportOptions);
//
//    if (credentials != null) {
//      optionsBuilder.setCredentials(credentials);
//    }
//
//    return optionsBuilder.build().getService();
//  }
//
//  public static void executeQuery(
//      BigQuery bigquery, String projectId, String query, RetryLoggingTracer tracer)
//      throws InterruptedException {
//    System.out.println("\n--- Submitting Query to BigQuery ---");
//    System.out.println("Query: " + query);
//    System.out.println("------------------------------------\n");
//
//    try {
//      QueryJobConfiguration queryConfig = QueryJobConfiguration.newBuilder(query).build();
//      String jobId = UUID.randomUUID().toString();
//      JobId jobInfo = JobId.of(projectId, jobId);
//
//      Job job = bigquery.create(JobInfo.of(jobInfo, queryConfig));
//      if (job != null) {
//        job = job.waitFor();
//        if (job != null && job.getStatus().getError() == null) {
//          TableResult result = job.getQueryResults();
//          System.out.println("\n--- Query Results Received Successfully ---");
//          for (FieldValueList row : result.iterateAll()) {
//            System.out.printf(
//                "corpus: %-20s count: %d%n",
//                row.get("corpus").getStringValue(), row.get("corpus_count").getLongValue());
//          }
//          tracer.operationSucceeded();
//        } else if (job != null && job.getStatus().getError() != null) {
//          System.err.println("Job failed with error: " + job.getStatus().getError());
//          tracer.operationFailed(new RuntimeException(job.getStatus().getError().getMessage()));
//        }
//      }
//    } catch (BigQueryException e) {
//      System.err.println("\nCaught BigQueryException: " + e.getMessage());
//      tracer.operationFailed(e);
//    }
//  }
//
//  /**
//   * Configures Java Util Logging (JUL) to output FINEST logs specifically for GAX and BigQuery
//   * retry packages.
//   */
//  public static void configureLogging() {
//    ConsoleHandler retryHandler = new ConsoleHandler();
//    retryHandler.setLevel(Level.ALL);
//    retryHandler.setFilter(
//        record -> {
//          String name = record.getLoggerName();
//          return name != null
//              && (name.startsWith("com.google.api.gax")
//                  || name.startsWith("com.google.cloud.bigquery"));
//        });
//    retryHandler.setFormatter(
//        new SimpleFormatter() {
//          private static final String format = "[GAX-JUL-LOG] [%-28s] %s%n";
//
//          @Override
//          public synchronized String format(java.util.logging.LogRecord lr) {
//            String source =
//                lr.getSourceClassName() != null ? lr.getSourceClassName() : lr.getLoggerName();
//            if (source.contains(".")) {
//              source = source.substring(source.lastIndexOf('.') + 1);
//            }
//            String method = lr.getSourceMethodName() != null ? "." + lr.getSourceMethodName() : "";
//            return String.format(format, source + method, formatMessage(lr));
//          }
//        });
//
//    Logger rootLogger = Logger.getLogger("");
//    rootLogger.setLevel(Level.ALL);
//    for (Handler handler : rootLogger.getHandlers()) {
//      rootLogger.removeHandler(handler);
//    }
//    rootLogger.addHandler(retryHandler);
//
//    Logger.getLogger("com.google.api.gax").setLevel(Level.FINEST);
//    Logger.getLogger("com.google.cloud.bigquery").setLevel(Level.FINEST);
//  }
//
//  /** Custom ApiTracer implementation that logs retry lifecycle events and counts attempts. */
//  public static class RetryLoggingTracer extends BaseApiTracer {
//    private final String operationName;
//    private final AtomicInteger totalAttempts = new AtomicInteger(0);
//    private final AtomicInteger retryAttempts = new AtomicInteger(0);
//    private final AtomicInteger successAttempts = new AtomicInteger(0);
//    private volatile boolean operationSucceeded = false;
//
//    public RetryLoggingTracer(String operationName) {
//      this.operationName = operationName;
//    }
//
//    @Override
//    public void attemptStarted(int attemptNumber) {
//      totalAttempts.set(Math.max(totalAttempts.get(), attemptNumber));
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] >>> Attempt #%d started.%n", operationName, attemptNumber);
//    }
//
//    @Override
//    public void attemptFailed(Throwable error, Duration delay) {
//      retryAttempts.incrementAndGet();
//      long delayMs = delay != null ? delay.toMillis() : 0;
//      String errorMsg = error != null ? error.getMessage() : "Unknown error";
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] <<< Attempt failed with error: [%s]. Scheduling retry in %d ms.%n",
//          operationName, errorMsg, delayMs);
//    }
//
//    public void attemptFailedDuration(Throwable error, java.time.Duration delay) {
//      retryAttempts.incrementAndGet();
//      long delayMs = delay != null ? delay.toMillis() : 0;
//      String errorMsg = error != null ? error.getMessage() : "Unknown error";
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] <<< Attempt failed with error: [%s]. Scheduling retry in %d ms.%n",
//          operationName, errorMsg, delayMs);
//    }
//
//    @Override
//    public void attemptSucceeded() {
//      successAttempts.incrementAndGet();
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] <<< Attempt SUCCEEDED! Total attempts completed: %d.%n",
//          operationName, totalAttempts.get());
//    }
//
//    @Override
//    public void attemptFailedRetriesExhausted(Throwable error) {
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] <<< Retries EXHAUSTED after %d attempts! Final error: %s%n",
//          operationName, totalAttempts.get(), (error != null ? error.getMessage() : "Unknown"));
//    }
//
//    @Override
//    public void attemptPermanentFailure(Throwable error) {
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] <<< Permanent failure! Error: %s%n",
//          operationName, (error != null ? error.getMessage() : "Unknown"));
//    }
//
//    @Override
//    public void operationSucceeded() {
//      this.operationSucceeded = true;
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] === Operation completed SUCCESSFULLY (Total attempts: %d, Retries: %d) ===%n",
//          operationName, totalAttempts.get(), retryAttempts.get());
//    }
//
//    @Override
//    public void operationFailed(Throwable error) {
//      this.operationSucceeded = false;
//      System.out.printf(
//          "[CUSTOM-API-TRACER] [%s] === Operation FAILED after %d attempts: %s ===%n",
//          operationName, totalAttempts.get(), (error != null ? error.getMessage() : "Unknown"));
//    }
//
//    public int getAttemptCount() {
//      return totalAttempts.get();
//    }
//
//    public int getRetryCount() {
//      return retryAttempts.get();
//    }
//
//    public int getSuccessCount() {
//      return successAttempts.get();
//    }
//
//    public boolean isOperationSucceeded() {
//      return operationSucceeded;
//    }
//  }
//
//  /** Factory that supplies the custom ApiTracer. */
//  public static class RetryLoggingTracerFactory implements ApiTracerFactory {
//    private final RetryLoggingTracer tracer;
//
//    public RetryLoggingTracerFactory(RetryLoggingTracer tracer) {
//      this.tracer = tracer;
//    }
//
//    @Override
//    public ApiTracer newTracer(ApiTracer parent, SpanName spanName, OperationType operationType) {
//      System.out.printf(
//          "[TRACER-FACTORY] newTracer requested for span=%s op=%s%n", spanName, operationType);
//      return tracer;
//    }
//  }
//
//  /** Simulates transient HTTP failures for the first N attempts, then forwards to live BigQuery. */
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
//  static class TransientErrorTransport extends HttpTransport {
//    private final int maxFailures;
//    private final HttpTransport liveTransport;
//    private final AtomicInteger requestCount = new AtomicInteger(0);
//    private final java.lang.reflect.Method buildRequestMethod;
//
//    public TransientErrorTransport(int maxFailures) {
//      this.maxFailures = maxFailures;
//      HttpTransport realTransport;
//      try {
//        realTransport =
//            com.google.api.client.googleapis.javanet.GoogleNetHttpTransport.newTrustedTransport();
//      } catch (Exception e) {
//        realTransport = new NetHttpTransport();
//      }
//      this.liveTransport = realTransport;
//      java.lang.reflect.Method m = null;
//      try {
//        m = HttpTransport.class.getDeclaredMethod("buildRequest", String.class, String.class);
//        m.setAccessible(true);
//      } catch (Exception ignored) {
//      }
//      this.buildRequestMethod = m;
//    }
//
//    @Override
//    protected LowLevelHttpRequest buildRequest(String method, String url) throws IOException {
//      int attempt = requestCount.incrementAndGet();
//      if (attempt <= maxFailures) {
//        System.out.printf(
//            "[Transport Injector] Attempt #%d -> Simulating transient HTTP 503 (rateLimitExceeded)%n",
//            attempt);
//        return new MockLowLevelHttpRequest() {
//          @Override
//          public LowLevelHttpResponse execute() throws IOException {
//            MockLowLevelHttpResponse response = new MockLowLevelHttpResponse();
//            response.setStatusCode(503);
//            response.setContentType(Json.MEDIA_TYPE);
//            response.setContent(
//                "{\"error\": {\"code\": 503, \"message\": \"Exceeded rate limits (simulated transient error)\", \"errors\": [{\"message\": \"Exceeded rate limits (simulated transient error)\", \"reason\": \"rateLimitExceeded\"}]}}");
//            return response;
//          }
//        };
//      }
//      System.out.printf(
//          "[Transport Injector] Attempt #%d -> Forwarding request to live BigQuery endpoint: %s%n",
//          attempt, url);
//      try {
//        return (LowLevelHttpRequest) buildRequestMethod.invoke(liveTransport, method, url);
//      } catch (Exception e) {
//        throw new IOException("Failed to delegate buildRequest to live transport", e);
//      }
//    }
//  }
//}
