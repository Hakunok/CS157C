# Primary Cypher Queries per Use Case

For report section D. These are the exact queries the app sends, copied from the service classes in `SocialGraph/src/main/java/com/socialgraph/service/`. `$name` values are query parameters filled in by the Java code (never string concatenation).

Every query that returns users uses the same projection (`UserMapper.USER_FIELDS`), shown as `<user fields>` below:

```cypher
u.username AS username, coalesce(u.name, u.username) AS name,
coalesce(u.email, '') AS email, coalesce(u.bio, '') AS bio
```

The password hash is never returned, except to the login check inside `Neo4jAuthService`.

| UC | Title | App page | Java method |
|---|---|---|---|
| 1 | User Registration | Create account | `Neo4jAuthService.register` |
| 2 | User Login | Log in | `Neo4jAuthService.login` |
| 3 | View Profile | My Profile | `Neo4jAuthService.findUser` |
| 4 | Edit Profile | Edit Profile | `Neo4jAuthService.updateProfile` |
| 5 | Follow Another User | Follow buttons on UC-9/10/11/12, plus "Follow by username" | `Neo4jSocialGraphService.follow` |
| 6 | Unfollow a User | Unfollow buttons, Following list | `Neo4jSocialGraphService.unfollow` |
| 7 | View Following and Followers | Following & Followers | `getFollowing`, `getFollowers` |
| 8 | Mutual Connections | Mutual Connections | `getMutualConnections` |
| 9 | Friend Recommendations | Recommendations | `getRecommendations` |
| 10 | View All Users | All Users | `UserSearchService.searchWithFollowStatus` (empty text) |
| 11 | Search Users | Search Users | `UserSearchService.searchWithFollowStatus`, `countUsers` |
| 12 | Explore Popular Users | Popular Users | `PopularUsersService.getPopularUsers` |
| 13 | Degrees of Separation | Degrees of Separation | `findShortestPath` |

---

## UC-1 User Registration

Java checks the required fields, username format (3–30 of `a-z 0-9 _`, stored lowercase), email format and password length (8+), then hashes the password with PBKDF2-HMAC-SHA256. Both queries run in one write transaction.

```cypher
// 1. Duplicate check
OPTIONAL MATCH (u:User {username: $username})
RETURN u IS NOT NULL AS taken

// 2. Create the user (only when not taken)
CREATE (u:User {
    username: $username, name: $name, email: $email,
    passwordHash: $passwordHash, bio: $bio,
    source: 'app', createdAt: datetime()
})
RETURN <user fields>
```

The `user_username` uniqueness constraint (created in `import.cypher`) also rejects duplicates. `source: 'app'` marks users created in the app, while imported users have `source: 'dataset'`.

## UC-2 User Login

```cypher
MATCH (u:User {username: $username})
RETURN <user fields>, coalesce(u.passwordHash, '') AS passwordHash
```

Java recomputes the PBKDF2 hash with the stored salt and compares in constant time. An unknown username and a wrong password give the same message, "Invalid username or password."

## UC-3 View Profile

Same lookup as UC-2. The hash is dropped before the `User` reaches the UI. The profile page also shows follower and following counts:

```cypher
OPTIONAL MATCH (u:User {username: $username})
RETURN CASE WHEN u IS NULL THEN 0 ELSE COUNT { (u)<-[:FOLLOWS]-() } END AS followers,
       CASE WHEN u IS NULL THEN 0 ELSE COUNT { (u)-[:FOLLOWS]->() } END AS following
```

## UC-4 Edit Profile

The username is not a parameter that can change. It only identifies the node.

```cypher
MATCH (u:User {username: $username})
SET u.name = $name, u.email = $email, u.bio = $bio, u.updatedAt = datetime()
RETURN <user fields>
```

## UC-5 Follow Another User

Java rejects a self-follow before any query runs ("You cannot follow yourself."). Then, in one write transaction:

```cypher
// 1. Do both users exist, and is there already a follow?
OPTIONAL MATCH (a:User {username: $source})
OPTIONAL MATCH (b:User {username: $target})
RETURN a IS NOT NULL AS sourceFound,
       b IS NOT NULL AS targetFound,
       CASE WHEN a IS NULL OR b IS NULL THEN false
            ELSE EXISTS { (a)-[:FOLLOWS]->(b) }
       END AS alreadyFollowing

// 2. Create the directed relationship (only when not already following)
MATCH (a:User {username: $source}), (b:User {username: $target})
MERGE (a)-[r:FOLLOWS]->(b)
ON CREATE SET r.createdAt = datetime()
```

If `alreadyFollowing` is true, the app shows "You already follow @name." and creates nothing. `createdAt` marks follows made in the app, while dataset follows have no properties.

## UC-6 Unfollow a User

```cypher
MATCH (:User {username: $source})-[r:FOLLOWS]->(:User {username: $target})
DELETE r
```

If no relationship was deleted, the app shows "You are not following @name."

## UC-7 View Following and Followers

Two queries, because the direction of the arrow is what makes them different.

```cypher
// Following: users I follow
MATCH (:User {username: $username})-[:FOLLOWS]->(u:User)
RETURN <user fields>
ORDER BY username

// Followers: users who follow me
MATCH (u:User)-[:FOLLOWS]->(:User {username: $username})
RETURN <user fields>
ORDER BY username
```

## UC-8 Mutual Connections

A single graph pattern in which both users point at the same node. No comparison happens in Java.

```cypher
MATCH (:User {username: $first})-[:FOLLOWS]->(u:User)<-[:FOLLOWS]-(:User {username: $second})
RETURN DISTINCT <user fields>
ORDER BY username
```

Before this runs, the app checks that both usernames exist and are different:

```cypher
OPTIONAL MATCH (u:User {username: $username})
RETURN u IS NOT NULL AS found
```

## UC-9 Friend Recommendations

```cypher
MATCH (me:User {username: $username})-[:FOLLOWS]->(:User)-[:FOLLOWS]->(u:User)
WHERE u <> me
  AND NOT EXISTS { (me)-[:FOLLOWS]->(u) }
WITH u, count(*) AS pathCount
RETURN <user fields>, pathCount
ORDER BY pathCount DESC, username
LIMIT $limit
```

How each rule is met:

- **Exactly two hops.** The pattern has exactly two `FOLLOWS` relationships, so users three or more hops away never match.
- **Excludes the user.** `u <> me`.
- **Excludes users already followed.** `NOT EXISTS { (me)-[:FOLLOWS]->(u) }`.
- **Each user appears only once.** `WITH u, count(*)` groups all paths to the same `u` into one row. `pathCount` is how many people you follow who follow them, and the app shows it as "followed by N people you follow".
- **Limit.** The app shows the top 100. Dataset accounts can have thousands of candidates.

## UC-10 View All Users

The search query from UC-11 with an empty search string, which matches everyone (including you and people you already follow). Pages of 20, sorted by username.

```cypher
MATCH (u:User)
WHERE u.username IS NOT NULL
  AND (toLower(coalesce(u.name, '')) CONTAINS $search
       OR u.username CONTAINS $search)
WITH u
ORDER BY u.username
SKIP $skip LIMIT $limit
MATCH (me:User {username: $me})
RETURN <user fields>,
       EXISTS { (me)-[:FOLLOWS]->(u) } AS following
ORDER BY username
```

`following` drives the "You" and "Following" badges and whether the row shows Follow or Unfollow.

## UC-11 Search Users

The query from UC-10 with the typed text (lowercased, leading `@` removed). `CONTAINS` gives full or partial, case-insensitive matching on name or username. The total for the "N matching users" label:

```cypher
MATCH (u:User)
WHERE u.username IS NOT NULL
  AND (toLower(coalesce(u.name, '')) CONTAINS $search
       OR u.username CONTAINS $search)
RETURN count(u) AS total
```

## UC-12 Explore Popular Users

```cypher
MATCH (u:User)
WHERE u.username IS NOT NULL
WITH u, COUNT { (u)<-[:FOLLOWS]-() } AS followerCount
ORDER BY followerCount DESC, u.username
SKIP $skip LIMIT $limit
MATCH (me:User {username: $me})
RETURN <user fields>, followerCount,
       EXISTS { (me)-[:FOLLOWS]->(u) } AS following
ORDER BY followerCount DESC, username
```

Popularity is the number of incoming `FOLLOWS` relationships. `COUNT { (u)<-[:FOLLOWS]-() }` is answered from each node's stored degree, so ranking all 81k users stays fast.

## UC-13 Find Degrees of Separation

After checking that both users exist and are different:

```cypher
MATCH (a:User {username: $source}), (b:User {username: $target})
MATCH p = shortestPath((a)-[:FOLLOWS*1..4]->(b))
UNWIND nodes(p) AS u
RETURN <user fields>
```

- The `->` arrow means only follows in the forward direction count, so A→D can exist while D→A does not.
- `*1..4` is the 4-hop limit.
- Degrees of separation = number of nodes on the path − 1.
- No rows means no path within 4 hops, and the app shows "No connection found".

## Dashboard and verification

```cypher
MATCH (u:User) RETURN count(u) AS total;           // 81,306 + registered users
MATCH ()-[r:FOLLOWS]->() RETURN count(r) AS total; // 1,768,135 + follows made in the app

// What came from the app rather than the dataset
MATCH (u:User {source: 'app'}) RETURN count(u);
MATCH ()-[r:FOLLOWS]->() WHERE r.createdAt IS NOT NULL RETURN count(r);
```

## Setup (database/import.cypher)

```cypher
CREATE CONSTRAINT user_userId IF NOT EXISTS FOR (u:User) REQUIRE u.userId IS UNIQUE;
CREATE CONSTRAINT user_username IF NOT EXISTS FOR (u:User) REQUIRE u.username IS UNIQUE;

LOAD CSV WITH HEADERS FROM 'file:///users_profiles.csv' AS row
CALL (row) {
  MERGE (u:User {userId: row.userId})
  SET u.username = row.username, u.name = row.name, u.email = row.email,
      u.bio = coalesce(row.bio, ''), u.passwordHash = coalesce(row.passwordHash, ''),
      u.source = 'dataset'
} IN TRANSACTIONS OF 10000 ROWS;

LOAD CSV WITH HEADERS FROM 'file:///follows.csv' AS row
CALL (row) {
  MATCH (a:User {userId: row.source})
  MATCH (b:User {userId: row.target})
  MERGE (a)-[:FOLLOWS]->(b)
} IN TRANSACTIONS OF 10000 ROWS;
```
