package com.score.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/**
 * JDBC 工具类
 *
 * <p>配置读取优先级（高 → 低），同名键逐项覆盖，便于“同一份 WAR 部署到不同环境”：</p>
 * <ol>
 *   <li>JVM 系统属性：-Djdbc.url / -Djdbc.username / -Djdbc.password</li>
 *   <li>环境变量：GRADE_DB_URL / GRADE_DB_USER / GRADE_DB_PASSWORD</li>
 *   <li>容器外部文件：${catalina.base}/conf/grade.properties</li>
 *   <li>打包在 WAR 内的 classpath:db.properties（兜底）</li>
 * </ol>
 * 第 3、4 条不需要重新打包即可改配置；第 1、2 条连文件都不用改。
 */
public class DBUtil {

    private static String driver;
    private static String url;
    private static String username;
    private static String password;
    /** 实际生效的配置来源，仅用于健康检查展示（不含口令） */
    private static String configSource = "classpath:db.properties";

    static {
        Properties base = new Properties();
        try (InputStream in = DBUtil.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in != null) {
                base.load(in);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        Properties ext = new Properties();
        String catalinaBase = System.getProperty("catalina.base");
        if (catalinaBase != null) {
            File f = new File(catalinaBase, "conf" + File.separator + "grade.properties");
            if (f.isFile()) {
                try (InputStream in = new FileInputStream(f)) {
                    ext.load(in);
                    configSource = f.getAbsolutePath();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }

        driver = pick(base, ext, "jdbc.driver", "GRADE_DB_DRIVER", "com.mysql.cj.jdbc.Driver");
        url = pick(base, ext, "jdbc.url", "GRADE_DB_URL", null);
        username = pick(base, ext, "jdbc.username", "GRADE_DB_USER", null);
        password = pick(base, ext, "jdbc.password", "GRADE_DB_PASSWORD", null);

        try {
            Class.forName(driver);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("JDBC 驱动未找到：" + driver, e);
        }
    }

    private static String pick(Properties base, Properties ext, String key, String envKey, String def) {
        String v = System.getProperty(key);
        if (notBlank(v)) {
            return v;
        }
        v = System.getenv(envKey);
        if (notBlank(v)) {
            return v;
        }
        v = ext.getProperty(key);
        if (notBlank(v)) {
            return v;
        }
        v = base.getProperty(key);
        if (notBlank(v)) {
            return v;
        }
        return def;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    /** 获取数据库连接 */
    public static Connection getConnection() {
        try {
            return DriverManager.getConnection(url, username, password);
        } catch (SQLException e) {
            throw new RuntimeException("获取数据库连接失败：" + e.getMessage(), e);
        }
    }

    /** 生效的连接串（不含口令），供健康检查输出 */
    public static String getUrl() {
        return url;
    }

    /** 生效的配置来源（文件路径或 classpath），供健康检查输出 */
    public static String getConfigSource() {
        return configSource;
    }

    /** 健康检查结果 */
    public static class PingResult {
        public final boolean up;
        public final long ms;
        public final String error;

        PingResult(boolean up, long ms, String error) {
            this.up = up;
            this.ms = ms;
            this.error = error;
        }
    }

    /**
     * 在限定时间内探测数据库是否可用。
     *
     * @param timeoutSec 登录超时（秒），用于让健康检查快速失败而不是挂住
     */
    public static PingResult ping(int timeoutSec) {
        long t0 = System.currentTimeMillis();
        int old = DriverManager.getLoginTimeout();
        try {
            DriverManager.setLoginTimeout(timeoutSec);
            try (Connection conn = DriverManager.getConnection(url, username, password);
                 Statement stmt = conn.createStatement()) {
                stmt.execute("SELECT 1");
                return new PingResult(true, System.currentTimeMillis() - t0, null);
            }
        } catch (Exception e) {
            return new PingResult(false, System.currentTimeMillis() - t0, brief(e));
        } finally {
            DriverManager.setLoginTimeout(old);
        }
    }

    /** 异常消息压缩成一行，避免健康检查输出被堆栈刷屏 */
    private static String brief(Exception e) {
        String msg = e.getMessage();
        if (msg == null) {
            msg = e.getClass().getSimpleName();
        }
        msg = msg.replaceAll("[\\r\\n]+", " ").trim();
        return msg.length() > 160 ? msg.substring(0, 160) + "..." : msg;
    }

    /** 关闭资源（用于查询操作：ResultSet + Statement + Connection） */
    public static void close(ResultSet rs, Statement stmt, Connection conn) {
        if (rs != null) {
            try {
                rs.close();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
        if (stmt != null) {
            try {
                stmt.close();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
    }

    /** 关闭资源（用于增删改操作：Statement + Connection） */
    public static void close(Statement stmt, Connection conn) {
        close(null, stmt, conn);
    }
}
