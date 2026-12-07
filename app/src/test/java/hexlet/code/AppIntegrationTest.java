package hexlet.code;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.RequestBody;
import okhttp3.FormBody;
import org.jsoup.Jsoup;
//import org.jsoup.helper.HttpConnection;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

//import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
//import java.net.HttpURLConnection;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
//import org.springframework.beans.factory.annotation.Autowired;

//import static org.jsoup.helper.Validate.fail;

import static hexlet.code.JdbcUtil.setting;
import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AppIntegrationTest {
    private static final OkHttpClient HTTP = new OkHttpClient();

    private final static int port = 7001; // не 7000, чтобы не конфликтовать
    private final int succesRequ = 200;
    private String baseUrl;
    private final AtomicReference<Throwable> startupError = new AtomicReference<>();
    private static Properties props;
    //@Autowired
    //private DataSource dataSource;

    /**
     * Инициализирует тестовое окружение перед выполнением всех тестов класса:
     * настраивает in-memory базу данных H2 (в режиме совместимости с PostgreSQL),
     * задаёт системные свойства для подключения к БД и порта приложения,
     * запускает сервер Javalin в фоновом daemon-потоке и блокирует выполнение,
     * пока сервер не станет доступен по адресу {@code http://127.0.0.1:{port}}.
     *
     * <p>Системные свойства, устанавливаемые в этом методе:
     * <ul>
     *   <li>{@code db.jdbcUrl} — URL H2 in-memory БД с режимом PostgreSQL и отложенным закрытием</li>
     *   <li>{@code db.user} / {@code db.password} — учётные данные для H2</li>
     *   <li>{@code app.port} — порт, на котором будет слушать Javalin</li>
     * </ul>
     *
     * <p>Поток сервера помечается как daemon, чтобы не блокировать завершение JVM.
     * В случае ошибки запуска исключение сохраняется в {@code startupError}
     * и печатается в stderr, но не пробрасывается наружу — это позволяет
     * диагностировать проблему в последующих тестах.
     *
     * @throws InterruptedException если поток был прерван во время ожидания готовности сервера
     */
    @BeforeAll
    void startServer() throws InterruptedException { //Exception {
        // H2 для тестов
        System.setProperty("db.jdbcUrl", "jdbc:h2:mem:testdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        System.setProperty("db.user", "sa");
        System.setProperty("db.password", "");
        System.setProperty("app.port", String.valueOf(port));

        // Если schema создаётся через DataSourceFactory.initSchema(...)
        // важно чтобы она создала таблицы в этой же H2.
        // Для этого DataSourceFactory тоже должен использовать эти свойства/профиль.

        // Запуск Javalin
        // В вашем App порт зашит в 7000. Для тестов лучше дать возможность менять порт.
        // Если менять порт невозможно — используйте 7000, но тогда позаботьтесь о конфликте.
        // Здесь допустим минимальный патч: config.jetty.port = Integer.getInteger("app.port", 7000);
        baseUrl = "http://127.0.0.1:" + port; //"http://localhost:" + port;

        Thread t = new Thread(() -> {
             try {
                // Вынесите/поддержите параметр app.port в App.
                // Если сейчас нельзя — скажите, я адаптирую под ваш текущий код.
                App.getApp().start();
             } catch (Throwable e) { //(Exception e) {
                //throw new RuntimeException(e);
                startupError.set(e);
                System.err.println("Ошибка запуска сервера:");
                e.printStackTrace();
             }
        });
        t.setName("app-server");
        t.setDaemon(true);
        t.start();
        // дождаться, пока сервер поднимется
        awaitServerUp();
    }

    private void awaitServerUp() throws InterruptedException {
        String healthUrl = baseUrl + "/health";
        IOException lastException = null;
        final int numOfIter = 300;
        final int timeSleep = 100;
        for (int i = 0; i < numOfIter; i++) { // 50
            Throwable error = startupError.get();
            if (error != null) {
                throw new AssertionError("App.start() завершился с ошибкой", error);
            }
            try {
                Request req = new Request.Builder().url(baseUrl + "/health").get().build();
                try (Response resp = HTTP.newCall(req).execute()) {
                    System.out.println("GET " + healthUrl
                            + " -> " + resp.code());
                    if (resp.code() == succesRequ) {
                        return;
                    }
                }
            } catch (IOException e) {
                lastException = e;
                System.out.println("Server is not ready: " + e.getMessage());
            }
            Thread.sleep(timeSleep);
        }
        AssertionError error = new AssertionError(
                "Server did not start: " + healthUrl
        );

        Throwable startupException = startupError.get();
        if (startupException != null) {
            error.initCause(startupException);
        }  else if (lastException != null) {
            error.initCause(lastException);
        }

        throw error;
    }
    @BeforeAll
    static void loadProps() throws IOException {
        props = new Properties();
        try (InputStream is = AppIntegrationTest.class.getClassLoader()
                .getResourceAsStream("application.properties")) {
            props.load(is);
        }
    }
    public static Connection connect() throws Exception {
        System.out.println("URL = " + System.getProperty("db.jdbcUrl"));
        System.out.println("USER = " + System.getProperty("db.user", "sa"));
        System.out.println("PASS = " + System.getProperty("db.password", ""));
        //return dataSource.getConnection();
        //return DriverManager.getConnection(
        //        System.getProperty("db.jdbcUrl"),
        //        System.getProperty("db.user", "sa"),
        //        System.getProperty("db.password", "")
        //);
        String url = props.getProperty("db.jdbcUrl");
        System.out.println("TEST URL = " + url);
        //return DriverManager.getConnection(
        //        props.getProperty("db.jdbcUrl"),
        //        props.getProperty("db.user", "sa"),
        //        props.getProperty("db.password", "")
        //);
        //String curUrl = props.getProperty("db.jdbcUrl", "jdbc:postgresql://localhost:5432/app");
        //String user = props.getProperty("db.user", "app");
        //String pass = props.getProperty("db.password", "andrey1987");
        String curUrl = setting("db.jdbcUrl", "JDBC_URL",
                "jdbc:postgresql://localhost:5432/app");
        String user = setting("db.user", "JDBC_USER", "app");
        String pass = setting("db.password", "JDBC_PASS", "andrey1987");
        return DriverManager.getConnection(curUrl, user, pass);
    }
    private Response exec(Request request) throws IOException {
        return HTTP.newCall(request).execute();
    }

    @Test
    void healthGetReturnsOkJson() throws IOException {
        Request req = new Request.Builder().url(baseUrl + "/health").get().build();
        try (Response resp = exec(req)) {
            assertThat(resp.code()).isEqualTo(succesRequ);
            String body = resp.body().string();
            assertThat(body).contains("\"ok\"");
        }
    }

    @Test
    void rootGetRendersIndex() throws IOException {
        Request req = new Request.Builder().url(baseUrl + "/").get().build();
        try (Response resp = exec(req)) {
            assertThat(resp.code()).isEqualTo(succesRequ);
            String html = resp.body().string();
            assertThat(html).contains("name=\"url\""); // индикатор, что это index (зависит от шаблона)
        }
    }

    @Test
    void usersPostOk() throws IOException {
        RequestBody form = new FormBody.Builder().add("a", "b").build();
        Request req = new Request.Builder().url(baseUrl + "/users").post(form).build();
        try (Response resp = exec(req)) {
            assertThat(resp.code()).isEqualTo(succesRequ);
            assertThat(resp.body().string()).contains("POST /users");
        }
    }

    @Test
    void urlsGetReturnsUrlsPage() throws IOException {
        Request req = new Request.Builder().url(baseUrl + "/urls").get().build();
        try (Response resp = exec(req)) {
            assertThat(resp.code()).isEqualTo(succesRequ);
            String html = resp.body().string();
            assertThat(html).contains("data-test"); // зависит от шаблона urls
        }
    }

    @Test
    void postUrlsInvalidUrlReturns422() throws IOException {
        final int errorCodeUnprocEntity = 422;
        FormBody form = new FormBody.Builder().add("url", "not-a-url").build();
        Request req = new Request.Builder().url(baseUrl + "/urls").post(form).build();
        try (Response resp = exec(req)) {
            assertThat(resp.code()).isEqualTo(errorCodeUnprocEntity);
        }
    }

    @Test
    void postUrlsInsertsOrUpsertsAndPageOpens() throws IOException {
        // 1) Вставка нового
        final int codeWarningMultChoices = 300;
        final int maxValCodeReturn = 399;
        String input = "https://example.com/path";
        FormBody form = new FormBody.Builder().add("url", input).build();
        Request req = new Request.Builder().url(baseUrl + "/urls").post(form).build();

        OkHttpClient client = new OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build();

        String location;
        //try (Response resp = exec(req)) {
        try (Response resp = client.newCall(req).execute()) {
            System.out.println("STATUS: " + resp.code());
            System.out.println("BODY: " + resp.body().string());
            assertThat(resp.code()).isBetween(codeWarningMultChoices, maxValCodeReturn);
            location = resp.header("Location");
        }

        assertThat(location).startsWith("/urls/");
        long id = extractId(location);

        try (var c = connect();
             var ps = c.prepareStatement("SELECT COUNT(*) FROM urls WHERE id = ?")) {
            ps.setLong(1, id);
            var rs = ps.executeQuery();
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        // 2) Страница /urls/{id} открывается и содержит требуемую разметку checks
        String pageHtml;
        Request get = new Request.Builder().url(baseUrl + "/urls/" + id).get().build();
        try (Response resp = exec(get)) {
            assertThat(resp.code()).isEqualTo(succesRequ);
            pageHtml = resp.body().string();
        }

        Document doc = Jsoup.parse(pageHtml);
        System.out.println("FORMS: " + doc.select("form").html());
        System.out.println("FULL HTML: " + pageHtml);
        // Форма проверки с ключевой разметкой
        assertThat(doc.select("form[method=post][action='/urls/" + id + "/checks']").size()).isGreaterThanOrEqualTo(1);
        assertThat(doc.select("table[data-test=checks] thead th").eachText())
                .contains("ID", "Код ответа", "h1", "title", "description", "Дата создания");

        // 3) Повторная вставка того же URL (должно не создать новую запись, но открыть ту же страницу)
        Request req2 = new Request.Builder().url(baseUrl + "/urls").post(form).build();
        OkHttpClient client2 = new OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
        String location2;
        //try (Response resp2 = exec(req2)) {
        try (Response resp2 = client2.newCall(req2).execute()) {
            assertThat(resp2.code()).isBetween(codeWarningMultChoices, maxValCodeReturn);
            location2 = resp2.header("Location");
        }

        long id2 = extractId(location2);
        assertThat(id2).isEqualTo(id);
        try (var c = connect();
             var ps = c.prepareStatement("SELECT COUNT(*) FROM urls WHERE id = ?")) {
            ps.setLong(1, id2);
            try (var rs = ps.executeQuery()) {
                rs.next();
                assertThat(rs.getLong(1)).isEqualTo(1L);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }


        // Страница открывается снова
        Request get2 = new Request.Builder().url(baseUrl + "/urls/" + id2).get().build();
        try (Response resp2 = exec(get2)) {
            assertThat(resp2.code()).isEqualTo(succesRequ);
            assertThat(resp2.body().string()).contains("table"); // мягкая проверка, т.к. шаблон может меняться
        }
    }

    private long extractId(String location) {
        Matcher m = Pattern.compile("/urls/(\\d+)").matcher(location);
        assertThat(m.find()).isTrue();
        return Long.parseLong(m.group(1));
    }
}
