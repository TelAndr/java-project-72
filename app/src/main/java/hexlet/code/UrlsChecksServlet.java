package hexlet.code;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.MediaType;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import javax.sql.DataSource;
//import javax.servlet.ServletException;
//import javax.servlet.http.HttpServlet;
//import javax.servlet.http.HttpServletRequest;
//import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
//import java.net.URLEncoder;
//import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
//import java.util.Map;

public class UrlsChecksServlet extends HttpServlet {

    private final DataSource ds;
    private final OkHttpClient http;
    private final String mockBaseUrl; // например http://localhost:12345/
    private record MockResult(String body, int statusCode) {

    }

    public UrlsChecksServlet(DataSource ds, OkHttpClient http, String mockBaseUrl) {
        this.ds = ds;
        this.http = http;
        this.mockBaseUrl = mockBaseUrl.endsWith("/") ? mockBaseUrl : mockBaseUrl + "/";
    }

    /*@Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        String path = req.getPathInfo();
        // Jetty может дать null, поэтому нормализуем
        if (path == null || path.equals("/")) {
            resp.setStatus(404);
            resp.getWriter().write("Not found");
            return;
        }

        // ожидаем: /{id}
        String[] parts = path.split("/");
        if (parts.length == 2 && !parts[1].isBlank()) {
            long id = Long.parseLong(parts[1]);
            try {
                var address = JdbcUtil.findUrlAddress(ds, id);
                if (address == null) {
                    resp.setStatus(404);
                    resp.getWriter().write("URL not found");
                    return;
                }

                String html = renderUrlPage(id, address, null);
                resp.setContentType("text/html; charset=UTF-8");
                resp.getWriter().write(html);
            } catch (SQLException e) {
                resp.setStatus(500);
                resp.getWriter().write("DB error: " + e.getMessage());
            }
            return;
        }

        resp.setStatus(404);
        resp.getWriter().write("Not found");
    } */
    /**
     * Обрабатывает GET-запрос страницы URL по его идентификатору.
     *
     * <p>Ожидает путь вида {@code /{id}}. Если путь отсутствует, не соответствует
     * этому формату или запись с указанным идентификатором не найдена, возвращает
     * ответ со статусом {@code 404}. При наличии записи формирует HTML-страницу
     * с адресом и списком выполненных проверок. Если проверок нет, отображает
     * соответствующее сообщение.</p>
     *
     * <p>При ошибке обращения к базе данных возвращает статус {@code 500}.</p>
     *
     * @param req HTTP-запрос, содержащий идентификатор в информации о пути
     * @param resp HTTP-ответ с HTML-страницей либо сообщением об ошибке
     * @throws ServletException если при обработке запроса возникла ошибка сервлета
     * @throws IOException если произошла ошибка ввода-вывода при формировании ответа
     */
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        final int errCodePageNotFound = 404;
        final int errCodeIntServErr = 500;
        String path = req.getPathInfo();
        if (path == null || path.equals("/")) {
            resp.setStatus(errCodePageNotFound);
            resp.getWriter().write("Not found");
            return;
        }

        // ожидаем: /{id}
        String[] parts = path.split("/");
        if (parts.length == 2 && !parts[1].isBlank()) {
            long id = 0;
            try {
                id = Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                resp.setStatus(errCodePageNotFound);
                resp.getWriter().write("Not found");
                return;
            }

            try {
                var address = JdbcUtil.findUrlAddress(ds, id);
                if (address == null) {
                    resp.setStatus(errCodePageNotFound);
                    resp.getWriter().write("URL not found");
                    return;
                }

                // собираем проверки
                StringBuilder rows = new StringBuilder();
                final boolean[] has = {false};

                JdbcUtil.streamChecksForUrl(ds, id, (checkId, type, remoteResponse, createdAt) -> {
                    has[0] = true;
                    rows.append("""
            <tr>
              <td>%d</td>
              <td>%s</td>
              <td>%s</td>
            </tr>
                        """.formatted(
                            checkId,
                            escapeHtml(type),
                            createdAt == null ? "" : escapeHtml(createdAt.toString())
                           ));
                });


                String checksHtml;
                if (!has[0]) {
                    checksHtml = "<p>Проверок пока нет.</p>";
                } else {
                    checksHtml = """
            <table border="1" cellpadding="6" cellspacing="0">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Тип</th>
                  <th>Дата</th>
                </tr>
              </thead>
              <tbody>
                %s
              </tbody>
            </table>
          """.formatted(rows);
                }

                String html = renderUrlPage(id, address, null, checksHtml);
                resp.setContentType("text/html; charset=UTF-8");
                resp.getWriter().write(html);

            } catch (SQLException e) {
                e.printStackTrace();
                resp.setStatus(errCodeIntServErr);
                resp.getWriter().write("DB error: " + e.getMessage());
            }

            return;
        }

        resp.setStatus(errCodePageNotFound);
        resp.getWriter().write("Not found");
    }
    /**
     * Обрабатывает POST-запрос на создание проверки URL.
     *
     * <p>Ожидаемый путь: {@code /{id}/checks}. Параметр формы {@code type}
     * задаёт тип проверки; если он отсутствует или пуст, используется {@code HTTP}.
     * Метод обращается к MockWebServer, сохраняет результат проверки URL и
     * создаёт запись проверки в базе данных. При успехе перенаправляет клиента
     * на страницу {@code /urls/{id}}.</p>
     *
     * <p>Если путь отсутствует или имеет неверный формат, устанавливает статус
     * {@code 404}. При ошибке записи результата в {@code url_checks} устанавливает
     * статус {@code 502}, а при ошибке создания записи проверки — {@code 500}.</p>
     *
     * @param req HTTP-запрос с идентификатором URL в пути и, при необходимости,
     *            параметром {@code type}
     * @param resp HTTP-ответ со статусом или перенаправлением
     * @throws ServletException если при обработке запроса возникла ошибка сервлета
     * @throws IOException если произошла ошибка ввода-вывода при формировании ответа
     */
    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        final int errCodeBadRequest = 400;
        final int errCodePageNotFound = 404;
        final int errCodeIntServErr = 500;
        final int errCodeBadGateway = 502;
        final int lengthParts = 3;
        String path = req.getPathInfo(); // например: /42/checks
        if (path == null) {
            resp.setStatus(errCodePageNotFound);
            return;
        }

        // ожидаем: /{id}/checks
        String[] parts = path.split("/");
        if (parts.length == lengthParts && !parts[1].isBlank() && "checks".equals(parts[2])) {
            long id = Long.parseLong(parts[1]);

            String type = req.getParameter("type"); // name="type" из формы
            if (type == null || type.isBlank()) {
                type = "HTTP";
            }

            // 1) вызов MockWebServer
            String remoteResponse;
            int statusCode;
            try {
                MockResult result = callMockCreateCheck(id, type);
                statusCode = result.statusCode();
                JdbcUtil.insertUrlCheck(ds, id, statusCode);

                if (statusCode >= errCodeBadRequest) {   // или statusCode >= 400
                    resp.setStatus(errCodeBadGateway);
                    resp.getWriter().write("Mock call failed: status " + statusCode);
                    return;
                }
                remoteResponse = result.body(); //callMockCreateCheck(id, type);
            } catch (IOException e) {
                // сетевая ошибка (таймаут, DNS и т.д.)
                resp.setStatus(errCodeBadGateway);
                return;
            } catch (SQLException e) {
                resp.setStatus(errCodeBadGateway);
                //resp.getWriter().write("Mock call failed: " + e.getMessage());
                resp.getWriter().write("DB insert url_checks failed: " + e.getMessage());
                return;
            }

            // 2) запись проверки в БД
            try {
                JdbcUtil.insertCheck(ds, id, type, remoteResponse);
            } catch (SQLException e) {
                resp.setStatus(errCodeIntServErr);
                resp.getWriter().write("DB insert failed: " + e.getMessage());
                return;
            }

            // 3) редирект обратно
            resp.sendRedirect("/urls/" + id);
            return;
        }

        resp.setStatus(errCodePageNotFound);
        resp.getWriter().write("Not found");
    }

    private MockResult callMockCreateCheck(long urlId, String type) throws IOException {
        String url = mockBaseUrl + "mock/checks";
        final int minRespCode = 200;
        final int maxRespCode = 300;

        String json = "{"
                + "\"urlId\":" + urlId + ","
                + "\"type\":\"" + escapeJson(type) + "\""
                + "}";

        RequestBody body = RequestBody.create(
                json,
                MediaType.parse("application/json; charset=utf-8")
        );

        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .build();

        var response = http.newCall(request).execute();
        String respBody = response.body() != null ? response.body().string() : "";

        //if (response.code() < minRespCode || response.code() >= maxRespCode) {
        //    throw new IOException("Mock status=" + response.code() + ", body=" + respBody);
        //}

        return new MockResult(respBody, response.code()); // return respBody;
    }
    //private String renderUrlPage(long id, String address, String msg) {
    //    String escapedAddress = escapeHtml(address);
    //    String escapedMsg = msg == null ? "" : escapeHtml(msg);

        // Jetty servlet mapping в контексте "/" => путь для редиректа и form action
        // делаем form action на относительный маршрут /urls/{id}/checks
    //    return """
    //  <!doctype html>
    //  <html lang="ru">
    //  <head><meta charset="utf-8"/><title>URL %d</title></head>
    //  <body>
    //    <h1>URL #%d</h1>
    //    <p>%s</p>

    //    <form method="post" action="/urls/%d/checks">
    //      <label>Тип проверки:
    //        <select name="type">
    //          <option value="HTTP">HTTP</option>
    //          <option value="PING">PING</option>
    //        </select>
    //      </label>
    //      <button type="submit">Создать проверку</button>
    //    </form>

    //    %s
    //  </body>
    //  </html>
    //  """.formatted(id, id, escapedAddress, id, msg == null ? "" : "<p>" + escapedMsg + "</p>");
    //}
    private String renderUrlPage(long id, String address, String msg, String checksHtml) {
        String escapedAddress = escapeHtml(address);
        String escapedMsg = msg == null ? "" : escapeHtml(msg);

        return """
      <!doctype html>
      <html lang="ru">
      <head><meta charset="utf-8"/><title>URL %d</title></head>
      <body>
        <h1>URL #%d</h1>
        <p>%s</p>

        <form method="post" action="/urls/%d/checks">
          <label>Тип проверки:
            <select name="type">
              <option value="HTTP">HTTP</option>
              <option value="PING">PING</option>
            </select>
          </label>
          <button type="submit">Создать проверку</button>
        </form>

        %s

        %s
      </body>
      </html>
      """.formatted(
                id,
                id,
                escapedAddress,
                id,
                checksHtml,
                escapedMsg.isBlank() ? "" : ("<p>" + escapedMsg + "</p>")
        );
    }
    private static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
