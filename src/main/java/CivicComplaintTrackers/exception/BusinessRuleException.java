package CivicComplaintTrackers.exception;

/** A rule of the application was broken. The message is safe to show to the user. */
public class BusinessRuleException extends RuntimeException {

    public BusinessRuleException(String message) {
        super(message);
    }
}