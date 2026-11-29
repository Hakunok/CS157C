# SocialGraph Backend Notes

- Frontend: Java 21+ and JavaFX (`Main.java`)
- Database: Neo4j 5, through the official Java driver
- Build: Maven (`mvn clean javafx:run`)
- Graph: `(:User)-[:FOLLOWS]->(:User)`

## Where each use case lives

| Use cases | Class |
|---|---|
| UC-1 to UC-4 (register, log in, view and edit profile) | `service/Neo4jAuthService` |
| UC-5 to UC-9, UC-13 (follow, unfollow, lists, mutual, recommendations, shortest path) | `service/SocialGraphService` (interface) → `service/Neo4jSocialGraphService` |
| UC-10, UC-11 (all users, search; paged) | `service/UserSearchService` |
| UC-12 (popular users; paged) | `service/PopularUsersService` |

The exact Cypher for each one is in `database/QUERIES.md`.

## Rules the services enforce

- Usernames are unique, stored lowercase, and never changed after registration.
- Passwords are stored as PBKDF2-HMAC-SHA256 hashes and never returned to the UI.
- Imported dataset users have an empty `passwordHash`, so they cannot log in (except the 20 demo accounts from `generate_profiles.py`).
- Follow rejects a self-follow and a duplicate follow with a clear message.
- Recommendations use exactly two hops, exclude yourself and users you already follow, list each user once, and show the top 100.
- Degrees of separation is the shortest *directed* path, at most 4 hops.
- All validation errors are `IllegalArgumentException`s, which the UI shows as red messages.
