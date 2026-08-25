import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.json.Json;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.gax.retrying.RetrySettings;
import com.google.api.gax.rpc.HeaderProvider;
import com.google.api.gax.tracing.ApiTracer;
import com.google.api.gax.tracing.ApiTracerFactory;
import com.google.api.gax.tracing.BaseApiTracer;
import com.google.api.gax.tracing.SpanName;
import com.google.auth.Credentials;
import com.google.auth.http.HttpTransportFactory;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.ServiceOptions;
import com.google.cloud.bigquery.BigQuery;
import com.google.cloud.bigquery.BigQueryError;
import com.google.cloud.bigquery.BigQueryException;
import com.google.cloud.bigquery.BigQueryOptions;
import com.google.cloud.bigquery.FieldValueList;
import com.google.cloud.bigquery.Job;
import com.google.cloud.bigquery.JobId;
import com.google.cloud.bigquery.JobInfo;
import com.google.cloud.bigquery.QueryJobConfiguration;
import com.google.cloud.bigquery.TableResult;
import com.google.cloud.http.HttpTransportOptions;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.threeten.bp.Duration;

public class OriginalApiTracerTest {
  private static BigQuery bigquery;
  private static MockHttpTransportFactory mockTransportFactory;
  private static String projectName;

  public static void main(String[] args) throws Exception {
    System.out.println("=================================================================");
    System.out.println(
        "Starting OriginalApiTracerTest (Original options.setApiTracerFactory approach)");
    System.out.println("=================================================================\n");

    // 1. Obtain Application Default Credentials (ADC) and project ID
    Credentials credential = null;
    try {
      credential =
          GoogleCredentials.getApplicationDefault()
              .createScoped(
                  Collections.singletonList("https://www.googleapis.com/auth/cloud-platform"));
    } catch (Exception e) {
      System.out.println(
          "ADC not found, proceeding with unauthenticated mock mode: " + e.getMessage());
    }

    projectName = ServiceOptions.getDefaultProjectId();
    if (projectName == null || projectName.isEmpty()) {
      projectName = System.getenv("GOOGLE_CLOUD_PROJECT");
    }
    if (projectName == null || projectName.isEmpty()) {
      projectName = "test-project";
    }

    // 2. Configure mock transport to return HTTP 503 backendError
    mockTransportFactory = new MockHttpTransportFactory(503, "Exceeded rate limits:");
    bigquery = getBigQueryService(credential, mockTransportFactory);

    // 3. Execute query on BigQuery public dataset
    executeQuery();
  }

  private static void executeQuery() throws InterruptedException {
    String query =
        "SELECT corpus, count(*) AS corpus_count "
            + "FROM `bigquery-public-data.samples.shakespeare` "
            + "GROUP BY corpus "
            + "ORDER BY corpus_count DESC "
            + "LIMIT 5;";

    QueryJobConfiguration.Builder queryBuilder = QueryJobConfiguration.newBuilder(query);
    QueryJobConfiguration queryConfig = queryBuilder.build();
    String jobId = UUID.randomUUID().toString();
    System.out.println("Executing query: " + query);
    JobId jobInfo = JobId.of(projectName, jobId);
    Job job = null;
    try {
      job = bigquery.create(JobInfo.of(jobInfo, queryConfig));
      if (job != null) {
        job = job.waitFor();
        logErrorIfAnyForGCloud(job);
      }
    } catch (BigQueryException e) {
      System.out.println("\n--- Caught BigQueryException ---");
      System.out.println("Reason: " + e.getReason());
      System.out.println("Status code: " + e.getCode());
      System.out.println("Is retryable: " + e.isRetryable());
      System.out.println(
          "Total HTTP attempts made by transport: " + mockTransportFactory.getRetryCount());
    }
  }

  private static void logErrorIfAnyForGCloud(Job job) throws InterruptedException {
    if (job == null) return;
    if (job.getStatus().getExecutionErrors() != null) {
      List<BigQueryError> errors = job.getStatus().getExecutionErrors();
      for (BigQueryError error : errors) {
        System.out.println(error.getMessage());
      }
    } else if (job.getStatus().getError() != null) {
      System.out.println(job.getStatus().getError().toString());
    } else {
      TableResult result = job.getQueryResults();
      for (FieldValueList row : result.iterateAll()) {
        System.out.printf(
            "corpus: %s, count: %d%n",
            row.get("corpus").getStringValue(), row.get("corpus_count").getLongValue());
      }
    }
  }

  private static BigQuery getBigQueryService(
      Credentials credentials, HttpTransportFactory factory) {
    BigQueryOptions.Builder options = BigQueryOptions.newBuilder();

    if (credentials != null) {
      options.setCredentials(credentials);
    }
    options.setProjectId(projectName);

    RetrySettings.Builder builder = ServiceOptions.getDefaultRetrySettings().toBuilder();
    builder.setMaxAttempts(6);
    builder.setRetryDelayMultiplier(2.0);
    builder.setInitialRetryDelay(Duration.ofSeconds(1));
    builder.setMaxRetryDelay(Duration.ofSeconds(32));
    builder.setTotalTimeout(Duration.ofSeconds(50));
    RetrySettings retrySettings = builder.build();

    HeaderProvider headerProvider =
        () -> {
          Map<String, String> headers = new HashMap<>();
          String appname = "INFA_CDI_Informatica Cloud Connector for Google BigQuery";
          headers.put("user-agent", appname);
          return headers;
        };
    options.setHeaderProvider(headerProvider);
    if (factory != null) {
      options.setTransportOptions(
          HttpTransportOptions.newBuilder().setHttpTransportFactory(factory).build());
    }
    options.setRetrySettings(retrySettings);

    // Original implementation: only sets ApiTracerFactory on BigQueryOptions
    options.setApiTracerFactory(new RetryLoggingTracerFactory());
    return options.build().getService();
  }

  /** Tracer logging all GAX ApiTracer lifecycle events. */
  static class RetryLoggingTracer extends BaseApiTracer {
    private final String operationName;

    RetryLoggingTracer(String operationName) {
      this.operationName = operationName;
    }

    @Override
    public Scope inScope() {
      return super.inScope();
    }

    @Override
    public void attemptStarted(int attemptNumber) {
      System.out.println(
          "[TRACER] [" + operationName + "] >>> Attempt #" + attemptNumber + " started.");
    }

    @Override
    public void attemptStarted(Object req, int attemptNumber) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] >>> Attempt #"
              + attemptNumber
              + " started with request: "
              + req);
    }

    @Override
    public void requestUrlResolved(String url) {
      System.out.println("[TRACER] [" + operationName + "] Request URL resolved: " + url);
    }

    @Override
    public void requestSent() {
      System.out.println("[TRACER] [" + operationName + "] Request sent to server.");
    }

    @Override
    public void batchRequestSent(long elementCount, long byteCount) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] Batch request sent: count="
              + elementCount
              + ", bytes="
              + byteCount);
    }

    @Override
    public void injectTraceContext(Map<String, String> context) {
      System.out.println("[TRACER] [" + operationName + "] Injected trace context: " + context);
    }

    @Override
    public void connectionSelected(String endpoint) {
      System.out.println("[TRACER] [" + operationName + "] Connection selected: " + endpoint);
    }

    @Override
    public void responseHeadersReceived(Map<String, Object> headers) {
      System.out.println("[TRACER] [" + operationName + "] Response headers received: " + headers);
    }

    @Override
    public void responseReceived() {
      System.out.println("[TRACER] [" + operationName + "] Response received from server.");
    }

    @Override
    public void attemptFailed(Throwable error, Duration delay) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] <<< Attempt failed. Scheduling retry in "
              + (delay == null ? "?" : delay.toMillis())
              + "ms. Error: "
              + (error == null ? null : error.getMessage()));
    }

    @Override
    public void attemptFailedDuration(Throwable error, java.time.Duration delay) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] <<< Attempt failed (java.time.Duration). Scheduling retry in "
              + (delay == null ? "?" : delay.toMillis())
              + "ms. Error: "
              + (error == null ? null : error.getMessage()));
    }

    @Override
    public void attemptFailedRetriesExhausted(Throwable error) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] <<< Retries EXHAUSTED: "
              + (error == null ? null : error.getMessage()));
    }

    @Override
    public void attemptPermanentFailure(Throwable error) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] <<< Permanent FAILURE: "
              + (error == null ? null : error.getMessage()));
    }

    @Override
    public void attemptCancelled() {
      System.out.println("[TRACER] [" + operationName + "] <<< Attempt CANCELLED.");
    }

    @Override
    public void attemptSucceeded() {
      System.out.println("[TRACER] [" + operationName + "] <<< Attempt SUCCEEDED.");
    }

    @Override
    public void lroStartSucceeded() {
      System.out.println("[TRACER] [" + operationName + "] LRO start SUCCEEDED.");
    }

    @Override
    public void lroStartFailed(Throwable error) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] LRO start FAILED: "
              + (error == null ? null : error.getMessage()));
    }

    @Override
    public void operationCancelled() {
      System.out.println("[TRACER] [" + operationName + "] === Operation CANCELLED ===");
    }

    @Override
    public void operationFailed(Throwable error) {
      System.out.println(
          "[TRACER] ["
              + operationName
              + "] === Operation FAILED: "
              + (error == null ? null : error.getMessage())
              + " ===");
    }

    @Override
    public void operationSucceeded() {
      System.out.println("[TRACER] [" + operationName + "] === Operation SUCCEEDED ===");
    }
  }

  /** Factory passed to options.setApiTracerFactory(...). */
  static class RetryLoggingTracerFactory implements ApiTracerFactory {
    @Override
    public ApiTracer newTracer(ApiTracer parent, SpanName spanName, OperationType operationType) {
      System.out.println(
          "[TRACER-FACTORY] newTracer called for span=" + spanName + " op=" + operationType);
      return new RetryLoggingTracer(spanName.toString());
    }
  }

  static class MockHttpTransportFactory implements HttpTransportFactory {
    private final int errorCode;
    private final String errorContent;
    private int retryCount;

    public MockHttpTransportFactory(int errorCode, String errorContent) {
      this.errorCode = errorCode;
      this.errorContent = errorContent;
      this.retryCount = 0;
    }

    public int getRetryCount() {
      return retryCount;
    }

    @Override
    public HttpTransport create() {
      return new MockHttpTransport() {
        @Override
        public LowLevelHttpRequest buildRequest(String method, String url) {
          return new MockLowLevelHttpRequest() {
            @Override
            public LowLevelHttpResponse execute() {
              MockLowLevelHttpResponse response = new MockLowLevelHttpResponse();
              response.setStatusCode(errorCode);
              response.setContentType(Json.MEDIA_TYPE);
              response.setContent(
                  String.format(
                      "{\"error\":{\"code\":%d,\"message\":\"%s\",\"errors\":[{\"message\":\"%s\",\"domain\":\"global\",\"reason\":\"backendError\"}]}}",
                      errorCode, errorContent, errorContent));
              retryCount++;
              System.out.println(
                  "[MockHttpTransport] Returning HTTP "
                      + errorCode
                      + " (attempt count: "
                      + retryCount
                      + ")");
              return response;
            }
          };
        }
      };
    }
  }
}
