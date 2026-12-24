package CivicComplaintTrackers.exception;

import java.security.Principal;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.HttpRequestMethodNotSupportedException;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final UserRepository userRepository;

    public GlobalExceptionHandler(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /** Available as ${currentUser} in every controller view (null when not logged in). */
    @ModelAttribute("currentUser")
    public User currentUser(Principal principal) {
        if (principal == null) {
            return null;
        }
        return userRepository.findByUsername(principal.getName()).orElse(null);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public Object handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return respond(request, HttpStatus.NOT_FOUND, "error", "Not found", ex.getMessage());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public Object handleNoResource(NoResourceFoundException ex, HttpServletRequest request) {
        return respond(request, HttpStatus.NOT_FOUND, "error", "Page not found",
                "The page you are looking for does not exist.");
    }

    @ExceptionHandler(BusinessRuleException.class)
    public Object handleBusinessRule(BusinessRuleException ex, HttpServletRequest request) {
        return respond(request, HttpStatus.BAD_REQUEST, "error", "Action not allowed", ex.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public Object handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return respond(request, HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                "You do not have permission to open this page.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Object handleUploadSize(MaxUploadSizeExceededException ex, HttpServletRequest request) {
        return respond(request, HttpStatus.PAYLOAD_TOO_LARGE, "error", "File too large",
                "The uploaded file is too large. The maximum allowed size is 2 MB.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public Object handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("Data integrity violation on {}: {}", request.getRequestURI(), ex.getMostSpecificCause().getMessage());
        return respond(request, HttpStatus.CONFLICT, "error", "Conflict",
                "This change conflicts with existing data. Please check the values and try again.");
    }

    @ExceptionHandler({HttpRequestMethodNotSupportedException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, HttpMessageNotReadableException.class})
    public Object handleBadRequest(Exception ex, HttpServletRequest request) {
        return respond(request, HttpStatus.BAD_REQUEST, "error", "Invalid request",
                "The request could not be understood.");
    }

    @ExceptionHandler(Exception.class)
    public Object handleAny(Exception ex, HttpServletRequest request) {
        log.error("Unexpected error on {}", request.getRequestURI(), ex);
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, "error", "Something went wrong",
                "An unexpected error occurred. Please try again later.");
    }

    // ------------------------------------------------------------------

    private Object respond(HttpServletRequest request, HttpStatus status, String view, String title, String message) {
        if (isAjax(request)) {
            return ResponseEntity.status(status).body(Map.of("error", message));
        }
        ModelAndView mav = new ModelAndView(view);
        mav.setStatus(status);
        mav.addObject("status", status.value());
        mav.addObject("title", title);
        mav.addObject("message", message);
        Principal principal = request.getUserPrincipal();
        if (principal != null) {
            mav.addObject("currentUser", userRepository.findByUsername(principal.getName()).orElse(null));
        }
        return mav;
    }

    private boolean isAjax(HttpServletRequest request) {
        String requestedWith = request.getHeader("X-Requested-With");
        String accept = request.getHeader("Accept");
        return "XMLHttpRequest".equals(requestedWith) || (accept != null && accept.contains("application/json"));
    }
}