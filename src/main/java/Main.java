// import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
// import com.google.api.client.http.HttpTransport;
// import com.google.api.client.http.LowLevelHttpRequest;
// import com.google.api.client.http.LowLevelHttpResponse;
// import com.google.api.client.json.Json;
// import com.google.api.client.json.JsonFactory;
// import com.google.api.client.json.jackson2.JacksonFactory;
// import com.google.api.client.testing.http.MockHttpTransport;
// import com.google.api.client.testing.http.MockLowLevelHttpRequest;
// import com.google.api.client.testing.http.MockLowLevelHttpResponse;
// import com.google.api.gax.retrying.RetrySettings;
// import com.google.api.gax.rpc.HeaderProvider;
// import com.google.auth.Credentials;
// import com.google.auth.http.HttpTransportFactory;
// import com.google.auth.oauth2.GoogleCredentials;
// import com.google.cloud.ServiceOptions;
// import com.google.cloud.bigquery.BigQuery;
// import com.google.cloud.bigquery.BigQueryError;
// import com.google.cloud.bigquery.BigQueryOptions;
// import com.google.cloud.bigquery.Job;
// import com.google.cloud.bigquery.JobId;
// import com.google.cloud.bigquery.JobInfo;
// import com.google.cloud.bigquery.QueryJobConfiguration;
// import com.google.cloud.http.HttpTransportOptions;
// import io.opentelemetry.api.OpenTelemetry;
// import io.opentelemetry.api.trace.Tracer;
// import io.opentelemetry.exporter.logging.LoggingSpanExporter;
// import io.opentelemetry.sdk.OpenTelemetrySdk;
// import io.opentelemetry.sdk.trace.SdkTracerProvider;
// import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
// import org.threeten.bp.Duration;
//
// private static BigQuery bigquery;
// private static String projectName = "";
// public static final String TYPE_VALUE = "service_account";
// public static final String TOKEN_URI_VALUE = "https://www.googleapis.com/oauth2/v4/token";
// private static String clientEmail;
// private static String privateKey;
//
// void main()
//    throws IOException, InterruptedException, GeneralSecurityException {
//  Credentials credential;
//  HttpTransport transport;
//  JsonFactory jsonFactory;
//  transport = GoogleNetHttpTransport.newTrustedTransport();
//  jsonFactory = new JacksonFactory();
//
//  clientEmail = "";
//  privateKey = "";
//  credential = getCredential(transport, jsonFactory);
//
//  final String tracerName = "Sample Tracer";
//
//  // Create TracerProvider that exports to a logger.
//  SdkTracerProvider tracerProvider =
//      SdkTracerProvider.builder()
//          .addSpanProcessor(SimpleSpanProcessor.builder(LoggingSpanExporter.create()).build())
//          .build();
//
//  // Create global OpenTelemetry instance using the TracerProvider.
//  OpenTelemetry otel = OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build();
//
//  // Create Tracer instance from the OpenTelemetry object. Tracers are used to create
//  // Spans. There can be multiple Tracers in an OpenTelemetry instance.
//  Tracer tracer = otel.getTracer(tracerName);
//  HttpTransportFactory bqTransportFactory =
//      new MockHttpTransportFactory(503, "Exceeded rate limits:");
//  bigquery = getBigQueryService2(tracer, credential, bqTransportFactory, jsonFactory);
//  executeQuery();
// }
//
// private static void executeQuery() throws InterruptedException {
//  String query = "";
//  QueryJobConfiguration.Builder queryBuilder = QueryJobConfiguration.newBuilder(query);
//  QueryJobConfiguration queryConfig = queryBuilder.build();
//  String jobId = UUID.randomUUID().toString();
//  IO.println("Executing query: " + query);
//  JobId jobInfo = JobId.of(projectName, jobId);
//  Job job = bigquery.create(JobInfo.of(jobInfo, queryConfig));
//
//  job = job.waitFor();
//  logErrorIfAnyForGCloud(job);
// }
//
// private static void logErrorIfAnyForGCloud(Job job) throws RuntimeException {
//  if (job.getStatus().getExecutionErrors() != null) {
//    List<BigQueryError> errors = job.getStatus().getExecutionErrors();
//    for (BigQueryError error : errors) {
//      IO.println(error.getMessage());
//    }
//    IO.println(errors.size());
//  } else if (job.getStatus().getError() != null) {
//    IO.println(job.getStatus().getError().toString());
//  }
// }
//
// public static Credentials getCredential(HttpTransport transport, JsonFactory jsonFactory)
//    throws NoSuchAlgorithmException, InvalidKeySpecException, IOException {
//  BigQueryJsonConnectionString connectString = new BigQueryJsonConnectionString();
//  connectString.setConnectionProperty(BigQueryJsonConnectionString.TYPE, TYPE_VALUE);
//  connectString.setConnectionProperty(BigQueryJsonConnectionString.PROJECT_ID, projectName);
//  connectString.setConnectionProperty(BigQueryJsonConnectionString.PRIVATE_KEY, privateKey);
//  connectString.setConnectionProperty(BigQueryJsonConnectionString.CLIENT_EMAIL, clientEmail);
//  connectString.setConnectionProperty(BigQueryJsonConnectionString.TOKEN_URI, TOKEN_URI_VALUE);
//  String credentialsString = connectString.getString();
//
//  return GoogleCredentials.fromStream(new ByteArrayInputStream(credentialsString.getBytes()));
// }
//
// private static BigQuery getBigQueryService2(
//    Tracer tracer, Credentials credentials, HttpTransportFactory factory, JsonFactory jsonFactory)
//    throws IOException {
//  BigQueryOptions.Builder options = BigQueryOptions.newBuilder();
//
//  options.setCredentials(credentials);
//  options.setProjectId(projectName);
//
//  RetrySettings.Builder builder = ServiceOptions.getDefaultRetrySettings().toBuilder();
//  builder.setMaxAttempts(3);
//  builder.setRetryDelayMultiplier(2.0);
//  builder.setInitialRetryDelay(Duration.ofSeconds(1));
//  builder.setMaxRetryDelay(Duration.ofSeconds(32));
//  builder.setTotalTimeout(Duration.ofSeconds(50));
//  RetrySettings retrySettings = builder.build();
//
//  HeaderProvider headerProvider =
//      () -> {
//        Map<String, String> headers = new HashMap<>();
//        String appname = "My app";
//        headers.put("user-agent", appname);
//        return headers;
//      };
//  options.setHeaderProvider(headerProvider);
//  if (factory != null) {
//    options.setTransportOptions(
//        HttpTransportOptions.newBuilder().setHttpTransportFactory(factory).build());
//  }
//  options.setRetrySettings(retrySettings);
//  options.setEnableOpenTelemetryTracing(true);
//  options.setOpenTelemetryTracer(tracer);
//  return options.build().getService();
// }
//
// static class MockHttpTransportFactory implements HttpTransportFactory {
//  private int errorCode;
//  private String errorContent;
//
//  public MockHttpTransportFactory(int errorCode, String errorContent) {
//    this.errorCode = errorCode;
//    this.errorContent = errorContent;
//  }
//
//  @Override
//  public HttpTransport create() {
//    return new MockHttpTransport() {
//      @Override
//      public LowLevelHttpRequest buildRequest(String method, String url) throws IOException {
//        return new MockLowLevelHttpRequest() {
//          @Override
//          public LowLevelHttpResponse execute() throws IOException {
//            MockLowLevelHttpResponse response = new MockLowLevelHttpResponse();
//            response.setStatusCode(errorCode);
//            response.setContentType(Json.MEDIA_TYPE);
//            response.setContent("{\"error\":\"" + errorContent + "\"}");
//            return response;
//          }
//        };
//      }
//    };
//  }
// }
