# <span style="color:hsl(236,80%,58%)">Learning GraphQL</span>

<img src="image/graphql-logo.png" alt="GraphQL" width="90"/>

This project shows **GraphQL** from both sides, with Spring for GraphQL 2.0, Spring Boot 4.1.2 and Java 27 (as of 2026). `graphql-service1` is the server: it has a schema, the code that answers queries, and a PostgreSQL database with students. `graphql-service2` is a client: it calls the server and offers the result as a plain REST API.

Sections 1 to 6 follow one query about one student: what the client may ask, how the server finds the answer, how it stays fast and protects itself, and what happens when something fails. Section 7 looks at the same query from the client's side. The later sections are for looking things up.

---

<a id="table-of-contents"></a>
## <span style="color:hsl(13,80%,58%)"><a name="h-00-table-of-contents"><img src="images/icons/heading/README/00-table-of-contents.svg" height="36" align="middle" alt="Table of Contents"></a></span>

1. 💡 [Why GraphQL?](#what-graphql-is-and-how-it-differs-from-rest)
2. 🗄️ [The Schema: What a Client May Ask](#the-schema-field-by-field)
3. 🔀 [How the Server Finds the Answer](#how-spring-for-graphql-wires-a-schema-to-code)
4. 📦 [Lists Without N+1 Calls](#the-n1-problem-and-whether-dataloader-is-used-here)
5. 🛡️ [Limits: What One Query May Cost](#limits)
6. ⚠️ [When Something Fails](#error-handling)
7. 🌐 [Calling GraphQL From a REST Service](#how-the-two-services-relate)
8. 🚧 [What This Demo Leaves Out](#what-this-demo-leaves-out)
9. 🚀 [Quick Start](#quick-start)
10. 📚 [API Reference](#graphql-api-reference)
11. ⏰ [A Scheduled Job That Runs Only Once](#shedlock-distributed-scheduling)
12. 📈 [Monitoring](#observability)
13. 🧪 [Tests](#tests)
14. 🧰 [Versions, Structure and Patterns](#tech-stack)

---

<a id="what-graphql-is-and-how-it-differs-from-rest"></a>
## <span style="color:hsl(150,80%,58%)">1. 💡 <a name="h-01-why-graphql"><img src="images/icons/heading/README/01-why-graphql.svg" height="36" align="middle" alt="Why GraphQL?"></a></span>

Imagine a page that shows a student's name, city and Java marks. With a typical REST API, the page has two problems:

- **It gets too little per call.** `/students/1`, `/students/1/address` and `/students/1/subjects` are three requests.
- **It gets too much in each answer.** Every response has all the fields that the author of the endpoint chose, not the three that the page needs.

You could build a special endpoint for this page, but the next page needs a different one.

With GraphQL, **the client describes the answer it wants**, and gets that in one request:

```graphql
{
  getStudent(id: "1") {
    fullName
    address { city }
    subjects(subjectType: Java) { marksObtained }
  }
}
```

```json
{ "data": { "getStudent": {
    "fullName": "John Smith",
    "address": { "city": "Delhi" },
    "subjects": [ { "marksObtained": 80.0 } ]
} } }
```

The answer has the shape of the query. This is the query we will follow through the server.

<img src="images/tables/README/why-graphql.webp" width="700" alt="Table: Why GraphQL? (Address, Who chooses the fields, Reading or changing, Contract, A new field, HTTP caching)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Why GraphQL? -->
| | REST | GraphQL |
|---|---|---|
| Address | One URL per resource | One URL for everything: `POST /graphql` |
| Who chooses the fields | The server | The client |
| Reading or changing | `GET`, `POST`, `PUT`, `DELETE` | A `query` or a `mutation` |
| Contract | Optional, for example OpenAPI | Always there: the schema |
| A new field | May need a new version of the API | Added to the schema; existing queries don't notice |
| HTTP caching | Works for every `GET` | Needs extra work, because everything is a `POST` |

</details>

GraphQL replaces only the outer layer of an application. The business rules, including who may see what, stay in the services below it, as they would with REST:

<p align="center">
  <img src="image/graphql-business-layer.png" alt="REST, GraphQL and RPC side by side on top of one business logic layer containing authorization, above a persistence layer" width="360"/>
</p>

<p align="center"><sub>Diagram: <a href="https://graphql.org/learn/thinking-in-graphs/">graphql.org — Thinking in Graphs</a>, MIT.</sub></p>

---

<a id="the-schema-field-by-field"></a>
<a id="schema-type-relationships-er-diagram"></a>
## <span style="color:hsl(287,80%,58%)">2. 🗄️ <a name="h-02-the-schema-what-a-client-may-ask"><img src="images/icons/heading/README/02-the-schema-what-a-client-may-ask.svg" height="36" align="middle" alt="The Schema: What a Client May Ask"></a></span>

A client can ask only for what the **schema** offers. The schema is a text file, [schema.graphqls](graphql-service1/src/main/resources/graphql/schema.graphqls), and it is written before the Java code. This is the part our query uses:

```graphql
type Query {
    getStudent(id: ID): StudentDto
}

type StudentDto {
    id: ID
    firstName: String
    lastName: String
    fullName: String
    email: String
    address: AddressDto
    subjects(subjectType: SubjectEnum): [SubjectDto]
}

type AddressDto { street: String  city: String }
type SubjectDto { id: ID  subjectName: String  marksObtained: Float }
enum SubjectEnum { All  Java  MySql  MongoDB }
```

How to read it:

- **`Query` is the entrance.** Each of its fields is something a client can start with. `Mutation` is the second entrance, for changes; its only field here is `createStudent`.
- **Types refer to each other.** A student has an address and a list of subjects, so a query can go from one to the next.
- **Any field can take arguments**, not only the first one. That is how `subjects(subjectType: Java)` filters a list inside the answer.
- **`!` means "never null".** Without it, a value may be missing. `names: [String!]!` is a list that is always there and has no empty places. For an argument, `!` means that the client has to give it.
- **`input` types are for arguments only.** `createStudent(student: StudentInput!)` takes a whole object this way.

The schema can also be queried itself, which is called **introspection**. GraphiQL, the query editor at `/graphiql`, uses it to offer completion and documentation.

The file has two more, unrelated examples: `helloWorld`, `names`, `message` and `fullName` show the simplest possible fields, and `authors` with their `posts` show lists inside lists ([section 4](#the-n1-problem-and-whether-dataloader-is-used-here)).

---

<a id="how-spring-for-graphql-wires-a-schema-to-code"></a>
<a id="resolver-architecture-in-this-codebase"></a>
<a id="query-execution-walkthrough-sequence-diagram"></a>
## <span style="color:hsl(64,80%,50%)">3. 🔀 <a name="h-03-how-the-server-finds-the-answer"><img src="images/icons/heading/README/03-how-the-server-finds-the-answer.svg" height="36" align="middle" alt="How the Server Finds the Answer"></a></span>

The server answers a query **field by field**. For each field in the query it calls one function, the field's **resolver** (graphql-java calls it a [`DataFetcher`][DataFetcher]). If the result is an object, the engine goes on with the fields the client asked for inside that object.

In Spring, a resolver is a controller method. [StudentGraphQlController](graphql-service1/src/main/java/com/org/graphql/controller/StudentGraphQlController.java) has these:

```java
@QueryMapping
public StudentDto getStudent(@Argument Long id) {
    return studentService.getStudent(id);
}

@SchemaMapping(typeName = "StudentDto", field = "address")
public AddressDto address(StudentDto student) {
    return studentService.getAddress(student.id());
}

@SchemaMapping(typeName = "StudentDto", field = "subjects")
public List<SubjectDto> subjects(StudentDto student, @Argument SubjectEnum subjectType) {
    return studentService.getSubjects(student.id(), subjectType);
}
```

- [`@QueryMapping`][QueryMapping] is for a field of `Query`, and [`@MutationMapping`][MutationMapping] for one of `Mutation`. The method has the same name as the field.
- [`@SchemaMapping`][SchemaMapping] is for a field of any other type. Its first parameter is the **parent**, the object that was resolved one step before: here the student.
- [`@Argument`][Argument] is an argument from the query, converted to the Java type.

Most fields need no method. If there is none, the engine reads the value from the parent object. That is enough for `firstName`, because the Java record has it:

```java
public record StudentDto(Long id, String firstName, String lastName, String email) { }
```

`fullName`, `address` and `subjects` aren't in the record, so they have methods. At startup, Spring compares the schema with the code and logs what doesn't fit ("GraphQL schema inspection"). It is only a log line: the application starts anyway, and a forgotten field is `null`.

This is the whole way of our query:

<img src="images/diagrams/readme-01-how-the-server-finds-the-answer.jpg" width="1000" alt="How the Server Finds the Answer">

If the query doesn't fit the schema, no resolver runs at all. And **a field the client leaves out costs nothing**: for `{ getStudent(id: "1") { firstName } }` only the first of the three selects is sent.

That is the reason why `address` and `subjects` aren't loaded together with the student. The price is one small select per field that is asked for. For one student that is fine. For a list it is a problem, and the next section is about it.

---

<a id="the-n1-problem-and-whether-dataloader-is-used-here"></a>
## <span style="color:hsl(201,80%,58%)">4. 📦 <a name="h-04-lists-without-n-1-calls"><img src="images/icons/heading/README/04-lists-without-n-1-calls.svg" height="36" align="middle" alt="Lists Without N+1 Calls"></a></span>

`authors` returns a list, and each author has posts:

```graphql
{ authors { name posts { title } } }
```

With a `@SchemaMapping` method for `posts`, the engine would call it once per author: one call for the list and then N calls for N authors. This is the **N+1 problem**. The client sees a single request, but with 100 authors the server would send 101 queries to its database.

The solution is to collect the authors first and ask for all their posts together. In Spring this is a [`@BatchMapping`][BatchMapping] method, which gets **all** the parents at once and returns the result for each of them ([AuthorGraphQlController](graphql-service1/src/main/java/com/org/graphql/controller/AuthorGraphQlController.java)):

```java
@BatchMapping(typeName = "Author", field = "posts")
public Map<AuthorDto, List<PostDto>> posts(List<AuthorDto> authors) {
    return authorService.getPostsByAuthor(authors);
}
```

<img src="images/diagrams/readme-02-lists-without-n-1-calls.jpg" width="914" alt="Lists Without N+1 Calls">

The class that waits and collects is a [`DataLoader`][DataLoader]. Spring creates one per request and field. It also remembers its results during that request, so it never asks for the same author twice.

`Post.author`, the way back, is batched too. `{ authors { posts { author { name } } } }` therefore takes three calls, one per level, however many authors there are. `GraphQlApiTest` counts them.

`AuthorService` keeps its data in memory, so here the calls are cheap either way. With a database, `getPostsByAuthor` would be one `SELECT … WHERE author_id IN (…)`. The fields of a student don't need batching, because `getStudent` returns one student and not a list.

---

<a id="limits"></a>
## <span style="color:hsl(338,80%,58%)">5. 🛡️ <a name="h-05-limits-what-one-query-may-cost"><img src="images/icons/heading/README/05-limits-what-one-query-may-cost.svg" height="36" align="middle" alt="Limits: What One Query May Cost"></a></span>

With REST, the server decides how much work a request can cause. With GraphQL the client writes the query, and it can write an expensive one:

- **Very deep.** An author has posts, and a post has an author, so `authors { posts { author { posts { …` can go on forever.
- **Very wide.** An **alias** gives a field a second name, so one request can ask for the same thing many times: `{ a: getStudent(id: 1) { id } b: getStudent(id: 1) { id } … }`.
- **Short, but large when written out.** A **fragment** is a named group of fields that can be used in many places. If a fragment has 20 fields and 20 students use it, two short lines ask for 400 fields.

[GraphQlLimitsConfig](graphql-service1/src/main/java/com/org/graphql/config/GraphQlLimitsConfig.java) sets two limits, and [QueryLimitsInstrumentation](graphql-service1/src/main/java/com/org/graphql/config/QueryLimitsInstrumentation.java) checks both before the first resolver runs:

<img src="images/tables/README/limits-what-one-query-may-cost.webp" width="700" alt="Table: Limits: What One Query May Cost (graphql.limits.max-depth, graphql.limits.max-complexity)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Limits: What One Query May Cost -->
| Setting in `application.yml` | Default | What it counts |
|---|---|---|
| `graphql.limits.max-depth` | 20 | Levels of nesting |
| `graphql.limits.max-complexity` | 300 | All the fields in the query, with every alias and every use of a fragment |

</details>

A query over a limit gets an error such as `maximum query depth exceeded 24 > 20` and no data.

graphql-java has ready-made classes for this (`MaxQueryDepthInstrumentation` and `MaxQueryComplexityInstrumentation`). This project counts for itself, because in version 25.1 the ready-made complexity limit counts the fields of a fragment only once, however often the fragment is used.

Why not much lower? GraphiQL's introspection query is 15 levels deep and has 230 fields, and it would be refused as well. An API without GraphiQL and introspection can choose lower limits.

The limits look at the query, not at the data. A short query for a long list is still expensive. For that you need [pagination](#what-this-demo-leaves-out).

---

<a id="error-handling"></a>
## <span style="color:hsl(115,80%,58%)">6. ⚠️ <a name="h-06-when-something-fails"><img src="images/icons/heading/README/06-when-something-fails.svg" height="36" align="middle" alt="When Something Fails"></a></span>

A GraphQL answer can have data and errors at the same time. If one field fails, it becomes `null`, the error goes into a list, and the other fields are still answered:

```graphql
{ getStudent(id: "9999") { firstName } helloWorld }
```

```json
{
  "errors": [ {
    "message": "Student not found with id: 9999",
    "path": ["getStudent"],
    "extensions": { "classification": "NOT_FOUND" }
  } ],
  "data": { "getStudent": null, "helloWorld": "Hello, GraphQL World!" }
}
```

So the HTTP status says little: this answer has status 200. **A client has to look at `errors`**, and so does its monitoring.

Only a query that was refused before it started, because of the schema or a limit, has no `data` at all. Its status is 400 if the client sends `Accept: application/graphql-response+json`, the newer media type, and 200 with plain `application/json`.

[GraphQlExceptionHandler](graphql-service1/src/main/java/com/org/graphql/exception/GraphQlExceptionHandler.java) turns exceptions into these errors. The `classification` tells the client whose fault it was:

<img src="images/tables/README/when-something-fails.webp" width="700" alt="Table: When Something Fails (The student doesn't exist, A value breaks a rule, such as @Email, An argument has the wrong type, such as id: &quot;abc&quot;, The query doesn't fit the schema, The query is over a limit, Anything …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: When Something Fails -->
| What happened | `classification` | Message |
|---|---|---|
| The student doesn't exist | `NOT_FOUND` | `Student not found with id: 9999` |
| A value breaks a rule, such as `@Email` | `BAD_REQUEST` | Which field, and what is wrong with it |
| An argument has the wrong type, such as `id: "abc"` | `BAD_REQUEST` | `Invalid value in: id` |
| The query doesn't fit the schema | `ValidationError`, from graphql-java | What doesn't fit |
| The query is over a limit | `ExecutionAborted`, from graphql-java | Which limit |
| Anything else | `INTERNAL_ERROR` | Only `Internal server error` |

</details>

The last line matters for security. The text of an unexpected exception can contain table names or addresses, so it goes to the log and not to the client.

The rules for input are annotations on [StudentInput](graphql-service1/src/main/java/com/org/graphql/model/StudentInput.java). They are checked because the argument is marked with `@Valid`:

```java
@MutationMapping
public StudentDto createStudent(@Argument @Valid StudentInput student) { … }
```

---

<a id="how-the-two-services-relate"></a>
## <span style="color:hsl(252,80%,58%)">7. 🌐 <a name="h-07-calling-graphql-from-a-rest-service"><img src="images/icons/heading/README/07-calling-graphql-from-a-rest-service.svg" height="36" align="middle" alt="Calling GraphQL From a REST Service"></a></span>

`graphql-service2` has no schema and no database. It is a client that offers part of the GraphQL API to callers who prefer REST. This shape is known as a **backend for frontend** (BFF).

[StudentClient](graphql-service2/src/main/java/com/org/graphql/client/StudentClient.java) contains the queries as text and sends them with Spring's [`HttpGraphQlClient`][HttpGraphQlClient]:

```java
return graphQlClient
        .document("""
                query GetStudentFiltered($id: ID!, $subType: SubjectEnum) {
                    getStudent(id: $id) {
                        id firstName lastName fullName email
                        address { street city }
                        subjects(subjectType: $subType) { id subjectName marksObtained }
                    }
                }
                """)
        .variable("id", id.toString())
        .variable("subType", subjectType)
        .retrieve("getStudent")
        .toEntity(StudentDto.class);
```

Values from the caller are sent as **variables**, never pasted into the text of the query. Otherwise a caller could change the query itself, as with SQL injection.

<img src="images/diagrams/readme-03-calling-graphql-from-a-rest-service.jpg" width="1000" alt="Calling GraphQL From a REST Service">

A REST caller expects a proper HTTP status. [ClientController](graphql-service2/src/main/java/com/org/graphql/controller/ClientController.java) translates:

<img src="images/tables/README/a-rest-caller-expects-a-proper-http-status-clientc.webp" width="700" alt="Table: How ClientController translates errors to an HTTP status (NOT_FOUND, BAD_REQUEST, or ValidationError for a value that doesn't fit the schema, Any other error, No connection within 5 seconds, or …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: How ClientController translates errors to an HTTP status -->
| Answer from `graphql-service1` | Status for the REST caller |
|---|---|
| `NOT_FOUND` | 404 |
| `BAD_REQUEST`, or `ValidationError` for a value that doesn't fit the schema | 400 |
| Any other error | 502 |
| No connection within 5 seconds, or no answer within 10 | 502, without the server's address |

</details>

The queries in `StudentClient` are only text, so the compiler can't tell when the schema has moved on. `StudentApiContractTest` can: it runs each of them against the server's real schema file.

The two services are not a **federation**, where several services each own a part of one common schema. Here there is one schema, one server and one client.

---

<a id="what-this-demo-leaves-out"></a>
## <span style="color:hsl(29,80%,58%)">8. 🚧 <a name="h-08-what-this-demo-leaves-out"><img src="images/icons/heading/README/08-what-this-demo-leaves-out.svg" height="36" align="middle" alt="What This Demo Leaves Out"></a></span>

These things are missing on purpose, to keep the example small. A real API needs them:

- **Login and permissions.** Anyone who can reach port 8080 can read every student, email included. The usual way is Spring Security: a login for `/graphql`, and `@PreAuthorize` on the service or resolver methods. In GraphQL, checking only the entrance is not enough. The same object can be reached in several ways, for example an author directly or through a post, so each sensitive field or service method has to check for itself.
- **Pagination.** `authors` returns all of them, which is fine for two. For real data, a list field takes arguments such as `first` and `after` and returns one page. Spring for GraphQL has support for this (`Connection` types).
- **A closed schema.** GraphiQL and introspection are switched on. For an API that isn't public, switch them off in production with `spring.graphql.graphiql.enabled: false` and `spring.graphql.schema.introspection.enabled: false`.
- **Authors in the database.** The tables `author` and `post` and their entities exist, but `AuthorService` doesn't use them yet.

---

<a id="quick-start"></a>
## <span style="color:hsl(166,80%,58%)">9. 🚀 <a name="h-09-quick-start"><img src="images/icons/heading/README/09-quick-start.svg" height="36" align="middle" alt="Quick Start"></a></span>

You need Java 27, Maven and Docker. Start the database and build the project:

```bash
docker compose -f docker-compose.postgres.yml up -d --wait
mvn clean verify
```

The database is a PostgreSQL container that all my projects share (`docker-compose.postgres.yml`, the same file in every repo). If it runs already, the command changes nothing. The tables of this project are in the schema `graphql`.

Then start the two services in two terminals:

```bash
java -jar graphql-service1/target/graphql-service1-0.0.1-SNAPSHOT.jar
java -jar graphql-service2/target/graphql-service2-0.0.1-SNAPSHOT.jar
```

<img src="images/tables/README/quick-start.webp" width="700" alt="Table: Quick Start (Query editor (GraphiQL), GraphQL API, REST API)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Quick Start -->
| What | Where |
|---|---|
| Query editor (GraphiQL) | http://localhost:8080/graphiql |
| GraphQL API | `POST` http://localhost:8080/graphql |
| REST API | http://localhost:8081/api/v1/students/1 |

</details>

GraphiQL loads its files from the internet. The first start creates the tables and four students, with the ids 1 to 4 (Flyway, [db/migration](graphql-service1/src/main/resources/db/migration)).

---

<a id="graphql-api-reference"></a>
<a id="rest-api-service-2--graphql-client"></a>
## <span style="color:hsl(303,80%,58%)">10. 📚 <a name="h-10-api-reference"><img src="images/icons/heading/README/10-api-reference.svg" height="36" align="middle" alt="API Reference"></a></span>

### <span style="color:hsl(80,80%,58%)">GraphQL, port 8080</span>

<img src="images/tables/README/graphql-port-8080.webp" width="700" alt="Table: GraphQL, port 8080 (getStudent(id), authors, helloWorld, names, message, fullName(firstName, lastName), fullNameRequestObject(request), createStudent(student) (mutation))">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: GraphQL, port 8080 -->
| Field | Returns |
|---|---|
| `getStudent(id)` | One student |
| `authors` | All authors, with their posts if you ask for them |
| `helloWorld`, `names`, `message` | Fixed sample values |
| `fullName(firstName, lastName)` | The two names joined |
| `fullNameRequestObject(request)` | The same, with one `input` object as the argument |
| `createStudent(student)` (mutation) | The new student |

</details>

To create a student, send this mutation:

```graphql
mutation CreateStudent($student: StudentInput!) {
    createStudent(student: $student) {
        id fullName
        subjects(subjectType: All) { subjectName marksObtained }
    }
}
```

with these variables:

```json
{
    "student": {
        "firstName": "Alice",
        "lastName": "Walker",
        "email": "alice@example.com",
        "street": "Baker St",
        "city": "London",
        "subjects": [ { "subjectName": "Java", "marksObtained": 95.0 } ]
    }
}
```

### <span style="color:hsl(217,80%,58%)">REST, port 8081</span>

<img src="images/tables/README/rest-port-8081.webp" width="700" alt="Table: REST, port 8081 (GET, GET, POST)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: REST, port 8081 -->
| Method | Path | What it does |
|---|---|---|
| GET | `/api/v1/students/{id}` | One student with all subjects |
| GET | `/api/v1/students/{id}/filter?subjectType=Java` | One student with only these subjects |
| POST | `/api/v1/students` | Creates a student; the body is the `student` object from above |

</details>

[insomnia-collection.json](insomnia-collection.json) has the requests of both APIs for the Insomnia client.

---

<a id="shedlock-distributed-scheduling"></a>
## <span style="color:hsl(354,80%,58%)">11. ⏰ <a name="h-11-a-scheduled-job-that-runs-only-once"><img src="images/icons/heading/README/11-a-scheduled-job-that-runs-only-once.svg" height="36" align="middle" alt="A Scheduled Job That Runs Only Once"></a></span>

`graphql-service1` also has an example that has nothing to do with GraphQL. Every five minutes, [StudentReportScheduler](graphql-service1/src/main/java/com/org/graphql/scheduler/StudentReportScheduler.java) logs the number of students. If the service runs on three machines, the report should still be written once and not three times.

**ShedLock** takes care of that. Before the job starts, each instance tries to write a lock into the table `shedlock`. Only one succeeds, and the others skip this run:

```yaml
shedlock:
  student-report:
    cron: "0 */5 * * * *"
    lock-at-most-for: 30s    # the lock ends then, even if the instance has crashed
    lock-at-least-for: 10s   # the lock stays that long, even if the job is done sooner
```

The second setting covers small differences between the machines' clocks: a job that takes a millisecond would otherwise be finished and unlocked before the slower clock reaches the same minute.

---

<a id="observability"></a>
## <span style="color:hsl(131,80%,58%)">12. 📈 <a name="h-12-monitoring"><img src="images/icons/heading/README/12-monitoring.svg" height="36" align="middle" alt="Monitoring"></a></span>

Both services publish their metrics at `/actuator/prometheus`. Prometheus and Grafana start with `docker compose up -d`:

<img src="images/tables/README/monitoring.webp" width="700" alt="Table: Monitoring (Prometheus, Grafana)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Monitoring -->
| Tool | URL |
|---|---|
| Prometheus | http://localhost:9091 |
| Grafana | http://localhost:3001 (admin / admin) |

</details>

Grafana already knows Prometheus as a data source. For a first dashboard, import number 19004 (Spring Boot).

<a id="logs-in-splunk"></a>
### <span style="color:hsl(100,80%,45%)">Logs in Splunk</span>

Every application writes its log to the console as text, and as JSON to its own file in the folder `logs`, for example `logs/graphql-service1.log`. Splunk can collect these files and make them searchable. The code doesn't know about Splunk.

Splunk starts only when you accept its [General Terms](https://www.splunk.com/en_us/legal/splunk-general-terms.html). If you do, copy `.env.example` to `.env` and remove the `#` before the two settings. Then:

```bash
docker compose up -d splunk        # the first start takes a minute or two
docker compose rm -sfv splunk      # stop it and delete what it has collected
```

Open http://localhost:8000 (`admin` / `observability`), choose "Search & Reporting" and search for `index=services`, or for one application with `index=services service=graphql-service1`. `index=services level=ERROR` shows only the errors.

Splunk reads the folder `logs` of this repo. `mvn spring-boot:run` always writes there; in all other cases, start the applications in the main folder of the repo, or set `LOG_DIR`. All `learning-*` projects use port 8000 for Splunk, so run it for one project at a time. [learning-observability](https://github.com/himnay/learning-observability#9-logs-in-splunk) explains how it works, and how it is done in production.

---

<a id="tests"></a>
## <span style="color:hsl(268,80%,58%)">13. 🧪 <a name="h-13-tests"><img src="images/icons/heading/README/13-tests.svg" height="36" align="middle" alt="Tests"></a></span>

`mvn verify` runs all the tests and needs Docker. `mvn test` leaves out the test with a database.

<img src="images/tables/README/tests.webp" width="700" alt="Table: Tests (GraphQlApiTest, StudentGraphQlControllerIT, StudentApiContractTest, ClientControllerTest)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Tests -->
| Test | What it checks |
|---|---|
| `GraphQlApiTest` | Batching, limits and errors, with the real schema but without a database |
| `StudentGraphQlControllerIT` | The whole server against PostgreSQL in a container (Testcontainers) |
| `StudentApiContractTest` | The REST service's queries against the server's schema, and the HTTP status for each kind of error |
| `ClientControllerTest` | The translation of a GraphQL error into an HTTP status |

</details>

---

<a id="tech-stack"></a>
<a id="project-structure"></a>
<a id="design-patterns-gang-of-four"></a>
## <span style="color:hsl(45,80%,50%)">14. 🧰 <a name="h-14-versions-structure-and-patterns"><img src="images/icons/heading/README/14-versions-structure-and-patterns.svg" height="36" align="middle" alt="Versions, Structure and Patterns"></a></span>

### <span style="color:hsl(182,80%,58%)">Versions (as of 2026)</span>

<img src="images/tables/README/versions-as-of-2026.webp" width="700" alt="Table: Versions (as of 2026) (Java, Spring Boot, Spring for GraphQL, PostgreSQL, ShedLock)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Versions (as of 2026) -->
| Technology | Version |
|---|---|
| Java | 27, with virtual threads |
| Spring Boot | 4.1.2 |
| Spring for GraphQL | 2.0.6, on graphql-java 25.1 |
| PostgreSQL | 19 in `docker-compose.postgres.yml`, 18 in the tests |
| ShedLock | 7.11.0 |

</details>

### <span style="color:hsl(319,80%,58%)">Where to find what</span>

```text
graphql-service1/               the GraphQL server
  src/main/java/com/org/graphql/
    controller/                 resolvers
    service/, repository/       business logic and database access
    model/                      records for answers and input
    entity/                     database rows
    exception/                  GraphQlExceptionHandler
    config/                     query limits, ShedLock
    scheduler/                  the scheduled job
  src/main/resources/
    graphql/schema.graphqls     the schema
    db/migration/               tables and sample data (Flyway)
graphql-service2/               the REST service
  src/main/java/com/org/graphql/
    client/StudentClient        the GraphQL queries
    controller/                 REST endpoints
docker-compose.postgres.yml     PostgreSQL, shared by all projects
docker-compose.yml              Prometheus, Grafana
```

### <span style="color:hsl(96,80%,58%)">Design patterns in the code</span>

<img src="images/tables/README/design-patterns-in-the-code.webp" width="700" alt="Table: Design patterns in the code (Strategy, Template Method, Builder)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design patterns in the code -->
| Pattern (GoF, "Gang of Four") | Where |
|---|---|
| Strategy | [SubjectFilterStrategy](graphql-service1/src/main/java/com/org/graphql/strategy/SubjectFilterStrategy.java): the rule that decides which subjects to keep |
| Template Method | [AbstractScheduler](graphql-service1/src/main/java/com/org/graphql/scheduler/base/AbstractScheduler.java) measures and logs; the subclass does the work |
| Builder | Lombok's [`@Builder`][Builder] on the entities |

</details>

<!-- Library classes mentioned above, linked to their source at the versions this project builds with. -->

[Argument]: https://github.com/spring-projects/spring-graphql/blob/v2.0.6/spring-graphql/src/main/java/org/springframework/graphql/data/method/annotation/Argument.java
[BatchMapping]: https://github.com/spring-projects/spring-graphql/blob/v2.0.6/spring-graphql/src/main/java/org/springframework/graphql/data/method/annotation/BatchMapping.java
[Builder]: https://github.com/projectlombok/lombok/blob/v1.18.48/src/core/lombok/Builder.java
[DataFetcher]: https://github.com/graphql-java/graphql-java/blob/v25.1/src/main/java/graphql/schema/DataFetcher.java
[DataLoader]: https://github.com/graphql-java/java-dataloader/blob/v6.0.0/src/main/java/org/dataloader/DataLoader.java
[HttpGraphQlClient]: https://github.com/spring-projects/spring-graphql/blob/v2.0.6/spring-graphql/src/main/java/org/springframework/graphql/client/HttpGraphQlClient.java
[MutationMapping]: https://github.com/spring-projects/spring-graphql/blob/v2.0.6/spring-graphql/src/main/java/org/springframework/graphql/data/method/annotation/MutationMapping.java
[QueryMapping]: https://github.com/spring-projects/spring-graphql/blob/v2.0.6/spring-graphql/src/main/java/org/springframework/graphql/data/method/annotation/QueryMapping.java
[SchemaMapping]: https://github.com/spring-projects/spring-graphql/blob/v2.0.6/spring-graphql/src/main/java/org/springframework/graphql/data/method/annotation/SchemaMapping.java
