package com.socialgraph.service;

import com.socialgraph.model.User;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.exceptions.ClientException;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import static com.socialgraph.service.UserMapper.USER_FIELDS;
import static com.socialgraph.service.UserMapper.normalizeUsername;

/**
 * User management use cases: UC-1 register, UC-2 log in,
 * UC-3 view profile, UC-4 edit profile.
 *
 * Passwords are stored only as PBKDF2-HMAC-SHA256 hashes in the format
 * iterations:base64(salt):base64(hash). database/generate_profiles.py
 * writes the same format for the demo accounts.
 */
public class Neo4jAuthService {

    private static final int ITERATIONS = 210_000;
    private static final int KEY_LENGTH = 256;
    private static final int SALT_LENGTH = 16;
    private static final int MAX_BIO_LENGTH = 280;

    private static final String USERNAME_PATTERN = "[a-z0-9_]{3,30}";
    private static final String EMAIL_PATTERN = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$";

    /** Profile fields plus the hash, used only inside this class. */
    private static final String FIELDS_WITH_HASH =
        USER_FIELDS + ", coalesce(u.passwordHash, '') AS passwordHash";

    private final Driver driver;
    private final SecureRandom random = new SecureRandom();

    public Neo4jAuthService(Driver driver) {
        this.driver = driver;
    }

    // ---------------------------------------------------------------
    // UC-1 Register
    // ---------------------------------------------------------------

    public User register(String name, String username, String email,
                         String password, String bio) {

        name = trim(name);
        email = trim(email);
        bio = trim(bio);

        if (name.isEmpty() || username == null || username.isBlank()
                || email.isEmpty() || password == null || password.isEmpty()) {
            throw new IllegalArgumentException(
                "Name, username, email, and password are required."
            );
        }

        username = normalizeUsername(username);

        if (!username.matches(USERNAME_PATTERN)) {
            throw new IllegalArgumentException(
                "Username must be 3-30 characters: letters, numbers, or underscores."
            );
        }
        validateEmail(email);
        validateBio(bio);

        if (password.length() < 8) {
            throw new IllegalArgumentException(
                "Password must contain at least 8 characters."
            );
        }

        Map<String, Object> params = Map.of(
            "username", username,
            "name", name,
            "email", email,
            "passwordHash", hashPassword(password),
            "bio", bio
        );

        try (Session session = driver.session()) {
            return session.executeWrite(tx -> {
                boolean taken = tx.run("""
                    OPTIONAL MATCH (u:User {username: $username})
                    RETURN u IS NOT NULL AS taken""",
                    params
                ).single().get("taken").asBoolean();

                if (taken) {
                    throw new IllegalArgumentException(
                        "Username @" + params.get("username") + " is already registered."
                    );
                }

                // source = 'app' separates registered users from dataset users.
                Record row = tx.run("""
                    CREATE (u:User {
                        username: $username,
                        name: $name,
                        email: $email,
                        passwordHash: $passwordHash,
                        bio: $bio,
                        source: 'app',
                        createdAt: datetime()
                    })
                    RETURN %s""".formatted(USER_FIELDS),
                    params
                ).single();

                return UserMapper.toUser(row);
            });
        } catch (ClientException ex) {
            // The unique constraint on username is the final safety net.
            if (ex.code().contains("ConstraintValidationFailed")) {
                throw new IllegalArgumentException(
                    "Username @" + username + " is already registered."
                );
            }
            throw ex;
        }
    }

    // ---------------------------------------------------------------
    // UC-2 Log in
    // ---------------------------------------------------------------

    public User login(String username, String password) {
        if (username == null || username.isBlank()
                || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Enter your username and password.");
        }

        Record row = findRowWithHash(normalizeUsername(username));

        // Same message for unknown user and wrong password, so the
        // login screen does not reveal which usernames exist.
        if (row == null || !verifyPassword(password, row.get("passwordHash").asString())) {
            throw new IllegalArgumentException("Invalid username or password.");
        }

        return UserMapper.toUser(row);
    }

    // ---------------------------------------------------------------
    // UC-3 View profile
    // ---------------------------------------------------------------

    /** Returns the user's public profile, or null if not found. */
    public User findUser(String username) {
        Record row = findRowWithHash(normalizeUsername(username));
        return row == null ? null : UserMapper.toUser(row);
    }

    private Record findRowWithHash(String username) {
        try (Session session = driver.session()) {
            return session.executeRead(tx -> {
                var result = tx.run("""
                    MATCH (u:User {username: $username})
                    RETURN %s""".formatted(FIELDS_WITH_HASH),
                    Map.of("username", username)
                );
                return result.hasNext() ? result.next() : null;
            });
        }
    }

    // ---------------------------------------------------------------
    // UC-4 Edit profile (username is never changed)
    // ---------------------------------------------------------------

    public User updateProfile(String username, String name, String email, String bio) {
        name = trim(name);
        email = trim(email);
        bio = trim(bio);

        if (name.isEmpty()) {
            throw new IllegalArgumentException("Name cannot be empty.");
        }
        validateEmail(email);
        validateBio(bio);

        Map<String, Object> params = Map.of(
            "username", normalizeUsername(username),
            "name", name,
            "email", email,
            "bio", bio
        );

        try (Session session = driver.session()) {
            return session.executeWrite(tx -> {
                var result = tx.run("""
                    MATCH (u:User {username: $username})
                    SET u.name = $name,
                        u.email = $email,
                        u.bio = $bio,
                        u.updatedAt = datetime()
                    RETURN %s""".formatted(USER_FIELDS),
                    params
                );

                if (!result.hasNext()) {
                    throw new IllegalArgumentException("User not found.");
                }
                return UserMapper.toUser(result.next());
            });
        }
    }

    // ---------------------------------------------------------------
    // Validation
    // ---------------------------------------------------------------

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static void validateEmail(String email) {
        if (!email.matches(EMAIL_PATTERN)) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
    }

    private static void validateBio(String bio) {
        if (bio.length() > MAX_BIO_LENGTH) {
            throw new IllegalArgumentException(
                "Bio must be at most " + MAX_BIO_LENGTH + " characters."
            );
        }
    }

    // ---------------------------------------------------------------
    // Password hashing (PBKDF2-HMAC-SHA256)
    // ---------------------------------------------------------------

    private String hashPassword(String password) {
        byte[] salt = new byte[SALT_LENGTH];
        random.nextBytes(salt);
        byte[] hash = deriveKey(password, salt, ITERATIONS);

        return ITERATIONS + ":"
            + Base64.getEncoder().encodeToString(salt) + ":"
            + Base64.getEncoder().encodeToString(hash);
    }

    /** Empty or malformed hashes never match, so dataset users cannot log in. */
    private boolean verifyPassword(String password, String stored) {
        try {
            String[] parts = stored.split(":");
            if (parts.length != 3) {
                return false;
            }

            int iterations = Integer.parseInt(parts[0]);
            if (iterations < 1 || iterations > 1_000_000) {
                return false;
            }

            byte[] salt = Base64.getDecoder().decode(parts[1]);
            byte[] expected = Base64.getDecoder().decode(parts[2]);
            if (salt.length != SALT_LENGTH || expected.length != KEY_LENGTH / 8) {
                return false;
            }

            return MessageDigest.isEqual(expected, deriveKey(password, salt, iterations));
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private byte[] deriveKey(String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .getEncoded();
        } catch (Exception ex) {
            throw new IllegalStateException("Password hashing failed.", ex);
        } finally {
            spec.clearPassword();
        }
    }
}
