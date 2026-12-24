package CivicComplaintTrackers.dto;

import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** All form objects in one file. */
public class FormDto {

    private FormDto() {
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class ComplaintForm {

        @NotBlank(message = "Please describe the problem")
        @Size(min = 15, max = 2000, message = "Description must be 15 to 2000 characters")
        private String description;

        @NotNull(message = "Please select a ward")
        private Long wardId;

        @Size(max = 255, message = "Address can have at most 255 characters")
        private String address;

        private Double latitude;
        private Double longitude;

        /** Optional: citizen may change the category suggested by AI. */
        private Long categoryId;

        /** True when the citizen saw the duplicate warning and still wants to submit. */
        private boolean submitAnyway;

        private MultipartFile photo;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class RegisterForm {

        @NotBlank(message = "Full name is required")
        @Size(max = 100, message = "Name can have at most 100 characters")
        private String fullName;

        @NotBlank(message = "Username is required")
        @Pattern(regexp = "^[A-Za-z0-9_.]{4,30}$", message = "Username must be 4-30 characters (letters, digits, _ or .)")
        private String username;

        @NotBlank(message = "Email is required")
        @Email(message = "Enter a valid email")
        @Size(max = 100)
        private String email;

        @Pattern(regexp = "^(\\d{10})?$", message = "Phone must be 10 digits")
        private String phone;

        @NotBlank(message = "Password is required")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).{8,64}$",
                message = "Password must be 8-64 characters and contain a letter and a number")
        private String password;

        @NotBlank(message = "Please confirm the password")
        private String confirmPassword;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class ProfileForm {

        @NotBlank(message = "Full name is required")
        @Size(max = 100, message = "Name can have at most 100 characters")
        private String fullName;

        @Pattern(regexp = "^(\\d{10})?$", message = "Phone must be 10 digits")
        private String phone;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class PasswordForm {

        @NotBlank(message = "Current password is required")
        private String currentPassword;

        @NotBlank(message = "New password is required")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).{8,64}$",
                message = "Password must be 8-64 characters and contain a letter and a number")
        private String newPassword;

        @NotBlank(message = "Please confirm the new password")
        private String confirmPassword;
    }

    /** Admin creates or edits an officer. Password is required on create, optional on edit. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class OfficerForm {

        @NotBlank(message = "Full name is required")
        @Size(max = 100)
        private String fullName;

        @NotBlank(message = "Email is required")
        @Email(message = "Enter a valid email")
        @Size(max = 100)
        private String email;

        @NotBlank(message = "Username is required")
        @Pattern(regexp = "^[A-Za-z0-9_.]{4,30}$", message = "Username must be 4-30 characters (letters, digits, _ or .)")
        private String username;

        @Pattern(regexp = "^(\\d{10})?$", message = "Phone must be 10 digits")
        private String phone;

        @NotNull(message = "Select a department")
        private Long departmentId;

        private Long wardId;

        @NotBlank(message = "Select a level")
        @Pattern(regexp = "JUNIOR|SENIOR", message = "Level must be JUNIOR or SENIOR")
        private String officerLevel;

        @Pattern(regexp = "^$|^(?=.*[A-Za-z])(?=.*\\d).{8,64}$",
                message = "Password must be 8-64 characters and contain a letter and a number")
        private String password;
    }
}