package edu.cvmatch.seed;

/** Where the seed command takes the shared training password from. */
@FunctionalInterface
public interface PasswordSource {

    /** The password characters; the caller wipes the array after use. */
    char[] read() throws SeedException;
}
