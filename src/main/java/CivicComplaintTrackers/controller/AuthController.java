package CivicComplaintTrackers.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import CivicComplaintTrackers.dto.FormDto.RegisterForm;
import CivicComplaintTrackers.exception.BusinessRuleException;
import CivicComplaintTrackers.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Login pages of the 3 portals and citizen registration. */
@Controller
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;

    @GetMapping("/citizen/login")
    public String citizenLogin(HttpServletRequest request, Model model) {
        return loginPage("citizen", request, model);
    }

    @GetMapping("/officer/login")
    public String officerLogin(HttpServletRequest request, Model model) {
        return loginPage("officer", request, model);
    }

    @GetMapping("/admin/login")
    public String adminLogin(HttpServletRequest request, Model model) {
        return loginPage("admin", request, model);
    }

    /** Model attributes for the login templates: loginError, logoutMessage, successMessage. */
    private String loginPage(String portal, HttpServletRequest request, Model model) {
        if (request.getParameter("error") != null) {
            HttpSession session = request.getSession(false);
            Object message = session == null ? null : session.getAttribute("loginError");
            if (session != null) {
                session.removeAttribute("loginError");
            }
            model.addAttribute("loginError", message != null ? message : "Invalid username or password");
        }
        if (request.getParameter("logout") != null) {
            model.addAttribute("logoutMessage", "You have been logged out successfully");
        }
        if (request.getParameter("registered") != null) {
            model.addAttribute("successMessage", "Registration successful. Please log in.");
        }
        return portal + "/login";
    }

    @GetMapping("/citizen/register")
    public String registerForm(Model model) {
        model.addAttribute("registerForm", new RegisterForm());
        return "citizen/register";
    }

    @PostMapping("/citizen/register")
    public String register(@Valid @ModelAttribute("registerForm") RegisterForm form,
                           BindingResult result, Model model) {
        if (result.hasErrors()) {
            return "citizen/register";
        }
        try {
            userService.registerCitizen(form);
        } catch (BusinessRuleException e) {
            model.addAttribute("errorMessage", e.getMessage());
            return "citizen/register";
        }
        return "redirect:/citizen/login?registered";
    }
}