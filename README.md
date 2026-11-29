# SocialGraph: CS 157C Team Project

A small social network built on a **Neo4j** graph database with a **Java 21 / JavaFX** desktop interface. Users register, follow each other, get friend recommendations, search, see popular users and find degrees of separation. All 13 required use cases run through the app.

The graph is loaded from the public **SNAP ego-Twitter** dataset (81,306 users, 1,768,135 follows) plus synthetic profile fields. See `database/DATA.md`.

## Property graph schema

```
                    (:User)-[:FOLLOWS]->(:User)
        follower ───────────FOLLOWS──────────▶ followed

 :User                                   :FOLLOWS
 ├─ userId        dataset id (unique)    └─ createdAt  only on follows made in the app
 ├─ username      unique, lowercase, never changes
 ├─ name
 ├─ email
 ├─ bio           optional
 ├─ passwordHash  PBKDF2, never shown
 ├─ source        'dataset' or 'app'
 └─ createdAt / updatedAt   app users only
```

- Constraints: `userId` is unique, and `username` is unique (which also gives an index for every lookup).
- There is one label and one relationship type. A follow is directed: `(a)-[:FOLLOWS]->(b)` means *a follows b*.

## Project layout

```
README.md                  this file
TESTING.md                 end-to-end test script + screenshot checklist
users.csv, follows.csv     cleaned SNAP data
database/
  README.md                how to start Neo4j and load the data
  DATA.md                  dataset source, preparation, real vs synthetic
  QUERIES.md               primary Cypher query for every use case (for the report)
  generate_profiles.py     synthetic names/emails/bios + demo logins
  import.cypher            constraints + LOAD CSV import
  setup.sh                 one-command Docker setup
SocialGraph/               JavaFX application (Maven)
  src/main/java/com/socialgraph/
    Main.java              UI: one page per use case
    ui/PagedList.java      reusable paged list (UC-10/11/12)
    model/User.java
    database/Neo4jConnection.java    driver from env vars
    service/
      Neo4jAuthService.java          UC-1 to UC-4
      SocialGraphService.java        interface for UC-5 to 9 and UC-13
      Neo4jSocialGraphService.java   its Neo4j implementation
      UserSearchService.java         UC-10, UC-11
      PopularUsersService.java       UC-12
      UserMapper.java                shared row → User mapping
```

## Run it

Requirements: Java 21+, Maven, Docker (for Neo4j), Python 3.

```bash
# 1. Database (once): generates profiles, starts Neo4j, imports the data
export NEO4J_PASSWORD='choose-a-password'
./database/setup.sh

# 2. App
cd SocialGraph
mvn clean javafx:run
```

Optional environment variables: `NEO4J_URI` (default `bolt://localhost:7687`) and `NEO4J_USERNAME` (default `neo4j`).

## Use cases → app pages

| UC | Page |
|---|---|
| 1 Register, 2 Log in | Welcome screen |
| 3 View Profile, 4 Edit Profile | My Profile, Edit Profile |
| 5 Follow | Follow buttons on All Users, Search, Popular, Recommendations, plus *Follow by username* |
| 6 Unfollow | Unfollow buttons, Following list |
| 7 Following & Followers | Following & Followers |
| 8 Mutual Connections | Mutual Connections |
| 9 Recommendations | Recommendations |
| 10 All Users | All Users |
| 11 Search | Search Users |
| 12 Popular | Popular Users |
| 13 Degrees of Separation | Degrees of Separation |

Every page header shows its UC number, so screenshots are labelled.
