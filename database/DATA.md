# Dataset and Data Preparation

## Dataset source

Our project uses the public **Social circles: Twitter** dataset from the
Stanford Network Analysis Project (SNAP).

Official dataset page:

https://snap.stanford.edu/data/egonets-Twitter.html

We used the file `twitter_combined.txt.gz`, which combines the edges from all
973 Twitter ego networks. The original dataset contains:

- 81,306 user nodes
- 1,768,149 directed follow relationships

The dataset consists of Twitter social circles, also called lists. It provides
anonymized numeric user IDs and directed follow relationships, but it does not
provide the profile information our application needs, such as names, email
addresses, biographies, or passwords.

The combined edge list was converted into the project's `follows.csv` file
before being imported into Neo4j.

The dataset citation is:

> J. McAuley and J. Leskovec. “Learning to Discover Social Circles in Ego
> Networks.” NIPS, 2012.

## Data preparation

The project stores the prepared data in two CSV files:

| File | Contents | Number of records |
|---|---|---:|
| `users.csv` | User IDs | 81,306 |
| `follows.csv` | Directed follow relationships | 1,768,135 |

Each row in `follows.csv` has the following format:

```text
source,target