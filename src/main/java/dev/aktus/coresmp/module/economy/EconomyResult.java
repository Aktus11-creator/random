package dev.aktus.coresmp.module.economy;

/**
 * Outcome of a money operation.
 *
 * @param balance the balance of the operation's primary account afterwards (the payer for payments),
 *                or -1 when the operation failed
 */
public record EconomyResult(Status status, long balance) {

    public enum Status {
        SUCCESS,
        INSUFFICIENT_FUNDS,
        MAX_BALANCE,
        NO_ACCOUNT,
        INVALID,
        ERROR
    }

    public static EconomyResult success(final long balance) {
        return new EconomyResult(Status.SUCCESS, balance);
    }

    public static EconomyResult fail(final Status status) {
        return new EconomyResult(status, -1);
    }

    public boolean success() {
        return status == Status.SUCCESS;
    }
}
