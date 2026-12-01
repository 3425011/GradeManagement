package com.score.servlet;

import com.score.util.DBUtil;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 健康检查端点：GET /grade-management/health
 *
 * <p>用途：一键启动脚本、监控探针、部署后自检。不依赖登录态，也不做任何写操作。</p>
 * <p>返回约定：数据库可用 → HTTP 200 + status=UP；数据库不可用 → HTTP 503 + status=DOWN，
 * 这样 curl/脚本只需判断状态码即可，不必解析 JSON。</p>
 */
@WebServlet("/health")
public class HealthServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        resp.setCharacterEncoding("UTF-8");
        resp.setContentType("application/json;charset=UTF-8");
        resp.setHeader("Cache-Control", "no-store");

        DBUtil.PingResult ping = DBUtil.ping(2);
        long uptimeSec = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;

        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"status\": \"").append(ping.up ? "UP" : "DOWN").append("\",\n");
        sb.append("  \"app\": \"grade-management\",\n");
        sb.append("  \"version\": \"1.0.0\",\n");
        sb.append("  \"context\": \"").append(esc(req.getContextPath())).append("\",\n");
        sb.append("  \"db\": \"").append(ping.up ? "UP" : "DOWN").append("\",\n");
        sb.append("  \"dbLatencyMs\": ").append(ping.ms).append(",\n");
        sb.append("  \"dbConfig\": \"").append(esc(DBUtil.getConfigSource())).append("\",\n");
        sb.append("  \"dbUrl\": \"").append(esc(DBUtil.getUrl())).append("\",\n");
        sb.append("  \"uptimeSec\": ").append(uptimeSec).append(",\n");
        sb.append("  \"javaVersion\": \"").append(esc(System.getProperty("java.version"))).append("\",\n");
        sb.append("  \"checkedAt\": \"").append(LocalDateTime.now().format(FMT)).append("\"");
        if (!ping.up) {
            sb.append(",\n  \"error\": \"").append(esc(ping.error)).append("\"");
        }
        sb.append("\n}\n");

        resp.setStatus(ping.up ? HttpServletResponse.SC_OK : HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        PrintWriter out = resp.getWriter();
        out.write(sb.toString());
        out.flush();
    }

    /** 最小 JSON 转义，避免配置里的反斜杠/引号破坏响应体 */
    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
