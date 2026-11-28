package edu.cvmatch.seed;

/** A seed failure with a fixed, value-free message. */
public class SeedException extends Exception {
    public SeedException(String message) {
        super(message, null, false, false);
    }
}
