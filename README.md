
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
- There is one label and one relationship type. A follow is directed: `(a)-[:FOLLOWS]->(b)` means **a follows b**.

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

### Prerequisites

Before running the application, make sure the following software is installed:

- Java JDK 21 or newer
- Apache Maven
- Docker Desktop or Docker Engine
- Python 3
- Bash

The following instructions are intended for macOS and Linux. Windows users can use WSL with Docker integration and a JavaFX-compatible graphical environment.

An internet connection is required during the initial setup to download the Neo4j Docker image and Maven dependencies.

Neo4j and JavaFX do not need to be installed manually. Docker provides Neo4j, and Maven downloads the required JavaFX dependencies.

### Step 1: Extract the project

Extract `project.zip` and locate the `source_code` directory.

Open a terminal and navigate to the `source_code` directory.

For example, if the ZIP was extracted to the Downloads folder:

```bash
cd ~/Downloads/project/source_code
```

Adjust the path according to where the project was extracted.

If running the project from a cloned GitHub repository, navigate to the repository root instead.

Verify that you are in the correct directory:

```bash
pwd
ls
```

The directory should contain the following:

```
README.md
TESTING.md
users.csv
follows.csv
database/
SocialGraph/
```

All database setup commands must be executed from this directory, not from inside the `SocialGraph` folder.

### Step 2: Verify the required software

Run the following commands:

```bash
java -version
mvn -version
docker --version
python3 --version
```

Make sure Java 21 or newer is installed and Maven is using a compatible JDK.

### Step 3: Start Docker

Open Docker Desktop and wait until the Docker engine is running.

Verify that Docker is available:

```bash
docker ps
```

If the command displays a container table without an error, Docker is ready.

### Step 4: Configure the Neo4j connection

In the terminal, run:

```bash
export NEO4J_PASSWORD="SocialGraphDemo2026"
export NEO4J_USERNAME="neo4j"
export NEO4J_URI="bolt://localhost:7687"
```

The password above is an example for a new local database. A different password of at least eight characters may be used.

If the Neo4j container already exists, use the password configured when that container was originally created.

These environment variables are used by the Java application to connect to Neo4j.

### Step 5: Set up the database

From the project root directory, run:

```bash
bash database/setup.sh
```

The setup script automatically:

1. Generates synthetic user profiles from the cleaned Twitter dataset.
2. Creates or starts the Neo4j Docker container.
3. Creates database uniqueness constraints and indexes.
4. Imports the user nodes.
5. Imports the directed FOLLOWS relationships.
6. Displays the final database counts.

The initial import may take several minutes because the dataset contains approximately 1.77 million relationships.

The expected counts for a fresh database are:

| Component | Count |
|---|---:|
| User nodes | 81,306 |
| FOLLOWS relationships | 1,768,135 |

Wait until the setup script finishes before launching the application.

The expected completion message is:

```
Done. Browser: http://localhost:7474   Bolt: bolt://localhost:7687
```

Verify that the Neo4j container is running:

```bash
docker ps
```

The container should be named `neo4j-socialgraph`.

### Step 6: Launch the application

In the same terminal session, navigate to the JavaFX application directory:

```bash
cd SocialGraph
```

Compile and launch the application:

```bash
mvn clean javafx:run
```

Maven will download any required dependencies, compile the Java source code, and launch the SocialGraph desktop application.

The SocialGraph welcome screen should appear.

Keep the terminal open while the application is running.

### Step 7: Use the application

From the welcome screen, users can:

- Create a new account.
- Log in using an existing account.
- View and edit their profile.
- Follow and unfollow other users.
- View followers and following lists.
- Find mutual connections.
- Explore friend recommendations.
- Browse and search users.
- View popular users.
- Find degrees of separation between users.

Demo account information, if needed, is documented in the database documentation.

See `TESTING.md` for detailed instructions on testing all 13 required use cases.

### Optional: Access Neo4j Browser

The database can also be inspected directly through Neo4j Browser.

Open the following URL in a web browser:

```
http://localhost:7474
```

Use the following connection information:

| Setting | Value |
|---|---|
| Connection URI | bolt://localhost:7687 |
| Username | neo4j |
| Password | The password configured in Step 4 |

To verify the number of users:

```cypher
MATCH (u:User)
RETURN count(u) AS totalUsers;
```

To verify the number of follow relationships:

```cypher
MATCH ()-[r:FOLLOWS]->()
RETURN count(r) AS totalRelationships;
```

Neo4j Browser is optional and is not required to use the JavaFX application.

### Running the application again

The database only needs to be imported during the initial setup.

To run the application again, open Docker Desktop and navigate to the project root directory.

Start the existing Neo4j container:

```bash
docker start neo4j-socialgraph
```

Configure the environment variables again if using a new terminal session:

```bash
export NEO4J_PASSWORD="SocialGraphDemo2026"
export NEO4J_USERNAME="neo4j"
export NEO4J_URI="bolt://localhost:7687"
```

Use the same password that was configured during the initial setup.

Wait until Neo4j has finished starting, then launch the application:

```bash
cd SocialGraph
mvn javafx:run
```

The database does not need to be imported again.

Registered accounts, profile updates, and follow relationships are stored persistently in the Docker volume `socialgraph_data`.

### Stopping the application

Close the SocialGraph application window.

To stop the Neo4j container:

```bash
docker stop neo4j-socialgraph
```

Stopping the container does not delete the database.

### Troubleshooting

#### Database setup script not found

If the following error appears:

```
bash: database/setup.sh: No such file or directory
```

Make sure the terminal is inside the project root directory containing `database/` and `SocialGraph/`.

Use:

```bash
pwd
ls
```

If currently inside the `SocialGraph` directory, return to the project root:

```bash
cd ..
```

Then run:

```bash
bash database/setup.sh
```

#### Docker is not running

Open Docker Desktop and wait until the Docker engine is ready.

Verify using:

```bash
docker ps
```

#### Database connection failed

Make sure the Neo4j container is running:

```bash
docker ps
```

If the container is stopped:

```bash
docker start neo4j-socialgraph
```

Check the Neo4j startup logs:

```bash
docker logs neo4j-socialgraph --tail 20
```

Wait until Neo4j has finished starting.

Make sure `NEO4J_PASSWORD`, `NEO4J_USERNAME`, and `NEO4J_URI` are configured in the same terminal session used to launch the application.

#### Incorrect database password

The password used by the Java application must match the password configured when the Neo4j container was created.

Changing the `NEO4J_PASSWORD` environment variable does not change the password of an existing database.

#### Port already in use

The default Neo4j ports are:

- 7474 for Neo4j Browser.
- 7687 for the Bolt database connection.

If another container or application is using these ports, identify the conflicting service and stop it if appropriate before starting SocialGraph.

Use:

```bash
docker ps
```

#### Java or Maven compilation errors

Verify the installed Java version:

```bash
java -version
mvn -version
```

Make sure Maven is using Java 21 or newer.

#### JavaFX or Netty warnings

Some Java versions may display warnings related to native access or deprecated methods.

These warnings are not necessarily fatal. If the SocialGraph window opens and connects to Neo4j successfully, the application can continue running.

### Environment variables

| Variable | Default value | Description |
|---|---|---|
| NEO4J_URI | bolt://localhost:7687 | Neo4j database connection URI |
| NEO4J_USERNAME | neo4j | Neo4j database username |
| NEO4J_PASSWORD | None | Required Neo4j database password |

No access to an external database server or the developers' computers is required. The application and database run locally on the user's computer.

## Use cases → app pages

| UC | Page |
|---|---|
| 1 Register, 2 Log in | Welcome screen |
| 3 View Profile, 4 Edit Profile | My Profile, Edit Profile |
| 5 Follow | Follow buttons on All Users, Search, Popular, Recommendations, plus **Follow by username** |
| 6 Unfollow | Unfollow buttons, Following list |
| 7 Following & Followers | Following & Followers |
| 8 Mutual Connections | Mutual Connections |
| 9 Recommendations | Recommendations |
| 10 All Users | All Users |
| 11 Search | Search Users |
| 12 Popular | Popular Users |
| 13 Degrees of Separation | Degrees of Separation |

Every page header shows its UC number, so screenshots are labelled.
