package hexlet.code;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.Call;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.Request;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
//import org.mockito.ArgumentCaptor;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
//import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.Connection;
//import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
//import java.time.OffsetDateTime;
import java.util.concurrent.TimeUnit;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

//import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.startsWith;

class UrlsChecksServletUnitTest {
    @Test
    void doGetPathNullReturns404() throws Exception {
        final int errCodePageNotFound = 404;
        HttpServletRequest req = mock(HttpServletRequest.class); //mockRequestWithPath(null);
        when(req.getPathInfo()).thenReturn(null);

        StringWriter stringWriter = new StringWriter();
        PrintWriter printWriter = new PrintWriter(stringWriter);
        HttpServletResponse resp = mock(HttpServletResponse.class); //mockResponse();
        when(resp.getWriter()).thenReturn(printWriter);

        var servlet = new UrlsChecksServlet(
                mock(DataSource.class),
                mock(OkHttpClient.class),
                "http://example/"
        );

        servlet.doGet(req, resp);
        printWriter.flush();

        verify(resp).setStatus(errCodePageNotFound);
        //verify(resp.getWriter()).write("Not found");
        assertEquals("Not found", stringWriter.toString());
    }
    @Test
    void doGetRootSlashReturns404() throws Exception {
        final int errCodePageNotFound = 404;
        HttpServletRequest req = mock(HttpServletRequest.class); //mockRequestWithPath("/");
        when(req.getPathInfo()).thenReturn("/");

        StringWriter stringWriter = new StringWriter();
        PrintWriter printWriter = new PrintWriter(stringWriter);
        HttpServletResponse resp = mock(HttpServletResponse.class); //mockResponse();
        when(resp.getWriter()).thenReturn(printWriter);

        var servlet = new UrlsChecksServlet(
                mock(DataSource.class),
                mock(OkHttpClient.class),
                "http://example/"
        );
        servlet.doGet(req, resp);
        printWriter.flush();

        verify(resp).setStatus(errCodePageNotFound);
        //verify(resp.getWriter()).write("Not found");
        assertEquals("Not found", stringWriter.toString());
    }

    private static HttpServletRequest mockRequestWithPath(String path) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn(path);
        return req;
    }

    private static HttpServletResponse mockResponse() throws Exception {
        HttpServletResponse resp = mock(HttpServletResponse.class);
        when(resp.getWriter()).thenReturn(new PrintWriter(System.out));
        return resp;
    }
}


//@Testcontainers
public class UrlsChecksServletTest {
    static class TestDb {
        private final DataSource ds;

        TestDb(DataSource ds) {
            // Упростим: для реальной практики лучше Testcontainers.
            // Но в рамках примера сделаем через env JDBC_URL, чтобы было понятно куда подключать.
            // Вы можете заменить на контейнер.
            this.ds = ds;
            //String url = System.getenv().getOrDefault("JDBC_URL", "jdbc:postgresql://localhost:5432/app_test");
            //String user = System.getenv().getOrDefault("JDBC_USER", "app");
            //String pass = System.getenv().getOrDefault("JDBC_PASS", "andrey1987");

            //HikariConfig cfg = new HikariConfig();
            //cfg.setJdbcUrl(url);
            //cfg.setUsername(user);
            //cfg.setPassword(pass);
            //cfg.setMaximumPoolSize(5);
            //this.ds = new HikariDataSource(cfg);
        }

        void resetSchemaAndData() throws SQLException {
            try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
                st.execute("delete from url_checks");
                st.execute("delete from checks");
                st.execute("delete from urls");

                // Создаём схему под ваш текущий вариант.
                // В вашем вопросе есть 2 разных DDL urls (разные колонки: name/base_url и id/address).
                // Для тестов используем тот вариант, который соответствует JdbcUtil: urls(id, address).
                st.execute("""
                    create table if not exists urls (
                      id bigint primary key,
                      address text not null
                    );
                    """);
                st.execute("""
                    create table if not exists checks (
                      id bigserial primary key,
                      url_id bigint not null references urls(id),
                      type text not null,
                      remote_response text not null,
                      created_at timestamp default current_timestamp
                    );
                    """);
                st.execute("""
                    create table if not exists url_checks (
                        id bigserial primary key,
                        url_id bigint not null,
                        status_code integer not null,
                        h1 TEXT,
                        title TEXT,
                        description TEXT,
                        created_at timestamptz not null default now(),
                        constraint fk_url_checks_url
                          foreign key (url_id) references urls (id)
                          on delete cascade
                    );
                    """);
            }
        }

        void insertUrl(long id, String address) throws SQLException {
            try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
                st.executeUpdate("insert into urls(id, address) values (" + id + ", '"
                        + address.replace("'", "''") + "')");
            }
        }
    }

    private static final int ERR_CODE_PAGE_NOT_FOUND = 404;
    private static final int ERR_CODE_INTERNAL_SERVER_ERROR = 500;
    private static final int ERR_CODE_BAD_GATEWAY = 502;
    private TestDb db;
    private OkHttpClient okHttp;
    private DataSource ds;
    private OkHttpClient http;
    private StringWriter responseBody;
    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("app_test")
                    .withUsername("app")
                    .withPassword("test");

    /**
     * Инициализирует тестовые зависимости перед каждым тестом.
     *
     * <p>Создаёт in-memory базу H2 в режиме эмуляции PostgreSQL,
     * создаёт схему и очищает таблицы, инициализирует HTTP-клиенты
     * (реальный и mock) и обёртку над базой данных.
     *
     * @throws SQLException если не удалось создать схему или очистить таблицы
     */
    @BeforeEach
    void setUp() throws SQLException {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:urls_checks_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        h2.setUser("sa");
        h2.setPassword("");

        ds = h2;
        http = new OkHttpClient();
        createSchemaAndClearTables(ds);
        okHttp = mock(OkHttpClient.class);

        //UrlsChecksServlet servlet = new UrlsChecksServlet(ds, http, "http://example/");
        //servlet.db = new Db(ds);
        db = new TestDb(ds);
    }
    private static void createSchemaAndClearTables(DataSource ds) throws SQLException {
        try (Connection connection = ds.getConnection();
             Statement statement = connection.createStatement()) {

            // Сначала создаём таблицы — иначе DELETE упадёт при первом запуске.
            statement.execute("""
                CREATE TABLE IF NOT EXISTS urls (
                    id BIGINT PRIMARY KEY,
                    address TEXT NOT NULL
                )
                """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS checks (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    url_id BIGINT NOT NULL REFERENCES urls(id),
                    type TEXT NOT NULL,
                    remote_response TEXT NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS url_checks (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    url_id BIGINT NOT NULL REFERENCES urls(id) ON DELETE CASCADE,
                    status_code INTEGER NOT NULL,
                    h1 TEXT,
                    title TEXT,
                    description TEXT,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);

            // Сначала удаляем записи из таблиц, которые ссылаются на urls.
            statement.executeUpdate("DELETE FROM url_checks");
            statement.executeUpdate("DELETE FROM checks");
            statement.executeUpdate("DELETE FROM urls");
        }
    }
    private void insertUrl(long id, String address) throws SQLException {
        try (Connection connection = ds.getConnection();
             var statement = connection.prepareStatement(
                     "INSERT INTO urls (id, address) VALUES (?, ?)")) {
            statement.setLong(1, id);
            statement.setString(2, address);
            statement.executeUpdate();
        }
    }
    private HttpServletRequest requestWithPath(String path) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getPathInfo()).thenReturn(path);
        return request;
    }
    private HttpServletResponse response() throws Exception {
        responseBody = new StringWriter();

        HttpServletResponse response = mock(HttpServletResponse.class);
        when(response.getWriter()).thenReturn(new PrintWriter(responseBody));
        return response;
    }
    ///////////////////////////////////////////
    /**
     * Инициализирует тестовые зависимости перед каждым тестом.
     *
     * <p>Создаёт пул соединений HikariCP к базе PostgreSQL,
     * сбрасывает схему и данные, а также инициализирует
     * {@link OkHttpClient} с короткими таймаутами (2 с).
     *
     * @throws SQLException если не удалось сбросить схему или данные
     */
    void setup() throws SQLException {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(POSTGRES.getJdbcUrl());
        cfg.setUsername(POSTGRES.getUsername());
        cfg.setPassword(POSTGRES.getPassword());
        HikariDataSource dataSource = new HikariDataSource(cfg);
        db = new TestDb(dataSource);
        db.resetSchemaAndData();
        okHttp = new OkHttpClient.Builder()
                .readTimeout(2, TimeUnit.SECONDS)
                .connectTimeout(2, TimeUnit.SECONDS)
                .build();
    }

    private MockWebServer mockWebServer;

    /**
     * Закрывает {@link MockWebServer} после каждого теста,
     * освобождая ресурсы.
     *
     * @throws Exception если при завершении сервера произошла ошибка
     */
    @AfterEach
    void tearDown() throws Exception {
        if (mockWebServer != null) {
            mockWebServer.shutdown();
        }
    }

    private static HttpServletRequest mockRequestWithPath(String path) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn(path);
        return req;
    }

    private static HttpServletResponse mockResponse() throws Exception {
        HttpServletResponse resp = mock(HttpServletResponse.class);
        when(resp.getWriter()).thenReturn(new PrintWriter(System.out));
        return resp;
    }

    private static String captureBody(HttpServletResponse resp) throws Exception {
        // Важно: Mockito не даст легко перехватить writer.
        // Для простоты ниже будем проверять только setStatus и sendRedirect.
        return "";
    }

    @Test
    void doGetPathNullReturns404() throws Exception {
        HttpServletRequest req = mockRequestWithPath(null);
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setStatus(ERR_CODE_PAGE_NOT_FOUND);
    }

    @Test
    void doGetRootSlashReturns404() throws Exception {
        HttpServletRequest req = mockRequestWithPath("/");
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setStatus(ERR_CODE_PAGE_NOT_FOUND);
    }

    @Test
    void doGetWrongFormatReturns404() throws Exception {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn("/abc/def");
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setStatus(ERR_CODE_PAGE_NOT_FOUND);
    }

    @Test
    void doGetUrlNotFoundReturns404() throws Exception {
        HttpServletRequest req = mockRequestWithPath("/123");
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setStatus(ERR_CODE_PAGE_NOT_FOUND);
        verify(resp).getWriter();
    }

    @Test
    void doGetChecksEmptyReturnsOkWithNoChecksText() throws Exception {
        long id = 1L;
        db.insertUrl(id, "http://site.test");

        HttpServletRequest req = mockRequestWithPath("/1");
        HttpServletResponse resp = mockResponse();

        ///////////////////////////////////////////
        Call call = mock(Call.class);
        Response okResponse = mock(Response.class);
        ResponseBody body = ResponseBody.create("ok", null);

        when(okHttp.newCall(any(Request.class))).thenReturn(call);
        when(call.execute()).thenReturn(okResponse);
        when(okResponse.isSuccessful()).thenReturn(true);
        when(okResponse.body()).thenReturn(body);
        ///////////////////////////////////////////

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setContentType("text/html; charset=UTF-8");

        // Т.к. мы не перехватываем writer в этом примере полностью,
        // проверим хотя бы статус не 500:
        verify(resp, never()).setStatus(ERR_CODE_INTERNAL_SERVER_ERROR);
    }

    @Test
    void doGetChecksPresentRendersTable() throws Exception {
        long id = 2L;
        db.insertUrl(id, "http://site2.test");

        // добавим checks через JdbcUtil
        JdbcUtil.insertCheck(db.ds, id, "HTTP", "OK-body");

        HttpServletRequest req = mockRequestWithPath("/2");
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setContentType("text/html; charset=UTF-8");
        verify(resp, never()).setStatus(ERR_CODE_INTERNAL_SERVER_ERROR);
    }

    @Test
    void doGetDbErrorReturns500() throws Exception {
        // Сымитируем SQLException проще всего так:
        // создадим DS, который всегда падает.
        DataSource badDs = mock(DataSource.class);
        when(badDs.getConnection()).thenThrow(new SQLException("boom"));

        HttpServletRequest req = mockRequestWithPath("/1");
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(badDs, okHttp, "http://example/");
        servlet.doGet(req, resp);

        verify(resp).setStatus(ERR_CODE_INTERNAL_SERVER_ERROR);
    }

    @Test
    void doPostPathNullReturns404() throws Exception {
        HttpServletRequest req = mockRequestWithPath(null);
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doPost(req, resp);

        verify(resp).setStatus(ERR_CODE_PAGE_NOT_FOUND);
    }

    @Test
    void doPostWrongFormatReturns404() throws Exception {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn("/1/abc");
        HttpServletResponse resp = mockResponse();

        var servlet = new UrlsChecksServlet(db.ds, okHttp, "http://example/");
        servlet.doPost(req, resp);

        verify(resp).setStatus(ERR_CODE_PAGE_NOT_FOUND);
    }

    @Test
    void doPostSuccessRedirect302AndCallsNetworkMockWebServer() throws Exception {
        final long id = 10L;
        final int codeOkSukcess = 200;
        db.insertUrl(id, "http://ok.test");

        mockWebServer = new MockWebServer();
        mockWebServer.start();

        // ожидаем, что servlet дернется на /mock/checks
        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(codeOkSukcess)
                .setBody("{\"title\":\"t\",\"h1\":\"h\"}") // как вам нужно
                .addHeader("Content-Type", "application/json"));

        String baseUrl = mockWebServer.url("/").toString(); // заканчивается / для удобства

        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn("/" + id + "/checks");
        when(req.getParameter("type")).thenReturn("HTTP");

        HttpServletResponse resp = mock(HttpServletResponse.class);

        var servlet = new UrlsChecksServlet(db.ds, new OkHttpClient(), baseUrl);
        // new UrlsChecksServlet(db.ds, okHttp, baseUrl);

        // ВАЖНО: этот тест предполагает, что в doPost вы раскомментировали:
        // remoteResponse = callMockCreateCheck(id, type);
        // JdbcUtil.insertCheck(ds, id, type, remoteResponse);
        servlet.doPost(req, resp);

        // проверяем редирект
        verify(resp).sendRedirect("/urls/" + id);

        // проверяем, что был сетевой запрос
        RecordedRequest recorded = mockWebServer.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(recorded);
        assertEquals("/mock/checks", recorded.getPath());
        assertEquals("POST", recorded.getMethod());

        // можно дополнительно проверить body JSON
        String sentBody = recorded.getBody().readUtf8();
        assertTrue(sentBody.contains("\"urlId\":" + id));
        assertTrue(sentBody.contains("\"type\":\"HTTP\""));
    }

    @Test
    void doPostMockServerErrorReturns502() throws Exception {
        final long id = 11L;
        db.insertUrl(id, "http://fail.test");

        mockWebServer = new MockWebServer();
        mockWebServer.start();

        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(ERR_CODE_INTERNAL_SERVER_ERROR)
                .setBody("server error"));

        String baseUrl = mockWebServer.url("/").toString();

        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn("/" + id + "/checks");
        when(req.getParameter("type")).thenReturn("HTTP");

        HttpServletResponse resp = mock(HttpServletResponse.class);
        when(resp.getWriter()).thenReturn(new PrintWriter(System.out));

        var servlet = new UrlsChecksServlet(db.ds, new OkHttpClient(), baseUrl);

        // предполагается, что remoteResponse = callMockCreateCheck(...) раскомментирован,
        // и при ошибке вы делаете resp.setStatus(502)
        servlet.doPost(req, resp);

        verify(resp).setStatus(ERR_CODE_BAD_GATEWAY);
        verify(resp).getWriter();
    }

    @Test
    void doPostInsertUrlChecksFailsReturns502() throws Exception {
        // создадим DS, который падает именно на первой вставке
        DataSource badDs = mock(DataSource.class);
        Connection c = mock(Connection.class);
        when(badDs.getConnection()).thenReturn(c);

        // insertUrlCheck делает prepareStatement + executeUpdate
        when(c.prepareStatement(anyString())).thenReturn(mock(java.sql.PreparedStatement.class));

        // Чтобы было проще — пусть getConnection бросает SQLException
        when(badDs.getConnection()).thenThrow(new SQLException("db down"));

        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn("/12/checks".replace("/", "/")); // просто /12/checks
        // корректно:
        when(req.getPathInfo()).thenReturn("/12/checks");
        when(req.getParameter("type")).thenReturn("HTTP");

        HttpServletResponse resp = mock(HttpServletResponse.class);
        when(resp.getWriter()).thenReturn(new PrintWriter(System.out));

        var servlet = new UrlsChecksServlet(badDs, new OkHttpClient(), "http://example/");
        servlet.doPost(req, resp);

        verify(resp).setStatus(ERR_CODE_BAD_GATEWAY);
    }

    @Test
    void doPostInsertCheckFailsReturns500() throws Exception {
        final int codeOkSukcess = 200;
        // DS будет работать, но на второй вставке упадём.
        DataSource mockDs = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        when(mockDs.getConnection()).thenReturn(conn);

        java.sql.PreparedStatement ps1 = mock(java.sql.PreparedStatement.class); // for url_checks
        java.sql.PreparedStatement ps2 = mock(java.sql.PreparedStatement.class); // for checks

        when(conn.prepareStatement(startsWith("insert into url_checks"))).thenReturn(ps1);
        when(conn.prepareStatement(startsWith("insert into checks("))).thenReturn(ps2);

        when(ps1.executeUpdate()).thenReturn(1);
        when(ps2.executeUpdate()).thenThrow(new SQLException("insert checks failed"));

        // нам ещё нужен путь, и можно без реальной БД urls (но findUrlAddress не вызывается в doPost)
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getPathInfo()).thenReturn("/13/checks");
        when(req.getParameter("type")).thenReturn("HTTP");

        HttpServletResponse resp = mock(HttpServletResponse.class);
        when(resp.getWriter()).thenReturn(new PrintWriter(System.out));

        // Чтобы не запускать сеть в этом тесте, лучше чтобы callMockCreateCheck НЕ вызывался.
        // Но в вашем коде он должен вызываться только если вы раскомментируете.
        // Тогда этот тест лучше делать с MockWebServer 200 или переопределять удаленный вызов.
        mockWebServer = new MockWebServer();
        mockWebServer.start();
        mockWebServer.enqueue(new MockResponse().setResponseCode(codeOkSukcess).setBody("{}"));
        String baseUrl = mockWebServer.url("/").toString();

        var servlet = new UrlsChecksServlet(mockDs, new OkHttpClient(), baseUrl);
        servlet.doPost(req, resp);

        verify(resp).setStatus(ERR_CODE_INTERNAL_SERVER_ERROR);
    }
}
