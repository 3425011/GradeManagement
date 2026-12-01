package com.score.servlet;

import com.score.entity.User;
import com.score.service.GradeService;
import com.score.service.UserService;
import com.score.util.StringUtil;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;

/**
 * 删除成绩控制器（仅教师可访问）
 * 安全约束：删除属于写操作，只接受 POST 提交（配合页面 confirm 二次确认），
 * GET 访问一律拒绝并提示，避免通过 URL 直接触发删除（CSRF / 被爬虫误删）。
 */
@WebServlet("/scoreDelete")
public class ScoreDeleteServlet extends HttpServlet {

    private final GradeService gradeService = new GradeService();
    private final UserService userService = new UserService();

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        // 写操作不允许通过 GET 触发
        request.setAttribute("msg", "删除操作必须通过页面按钮提交");
        response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
        request.getRequestDispatcher("/error.jsp").forward(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        User loginUser = (User) request.getSession().getAttribute("loginUser");
        if (loginUser == null) {
            response.sendRedirect(request.getContextPath() + "/login");
            return;
        }
        if (!userService.isTeacher(loginUser)) {
            request.setAttribute("msg", "您无权访问该页面");
            request.getRequestDispatcher("/error.jsp").forward(request, response);
            return;
        }

        Integer id = StringUtil.toInteger(request.getParameter("id"));
        String error = id == null ? "参数错误" : gradeService.deleteGrade(id, loginUser);

        HttpSession session = request.getSession();
        session.setAttribute("msg", error == null ? "成绩删除成功" : error);
        response.sendRedirect(request.getContextPath() + "/scoreQuery");
    }
}
