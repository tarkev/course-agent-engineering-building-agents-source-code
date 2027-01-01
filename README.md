# Agent Engineering: Building Agents: source code

Source code for the Tarkev course
[*Agent Engineering: Building Agents*](https://tarkev.com/o/tarkev/courses/agent-engineering-building-agents?lang=en).

The course builds one application in Java, the Order Support Assistant, and each folder holds the
complete application as it stands after that module. Module 1 is the starter project.

| After module | Project |
| --- | --- |
| 1. Orientation | [`code/module-01`](code/module-01) |
| 2. LLM Foundations | [`code/module-02`](code/module-02) |
| 3. Tool Calling and Structured Interaction | [`code/module-03`](code/module-03) |
| 4. Agent Fundamentals | [`code/module-04`](code/module-04) |
| 5. Context Engineering | [`code/module-05`](code/module-05) |
| 6. Building Reliable Agents | [`code/module-06`](code/module-06) |
| 7. Building Agents with LangChain4j | [`code/module-07`](code/module-07) |
| 8. Stateful Agents and Durable Execution | [`code/module-08`](code/module-08) |
| 9. Memory, Retrieval, and RAG | [`code/module-09`](code/module-09) |
| 10. Agent Architecture and Multi-Agent Systems | [`code/module-10`](code/module-10) |
| 11. Testing and Evaluating Agents | [`code/module-11`](code/module-11) |
| 12. Observability and Monitoring | [`code/module-12`](code/module-12) |
| 13. Deploying Agents to Production | [`code/module-13`](code/module-13) |
| 14. Agent Security and Safety | [`code/module-14`](code/module-14) |
| 15. Production Agent System Design | [`code/module-15`](code/module-15) |
| 16. Capstone: Build and Operate a Production Agent | [`code/module-16`](code/module-16) |

## Run a project

You need JDK 21, Docker, and [Ollama](https://ollama.com), which runs the model on your own machine:
no API key and no account. Each project includes the Gradle wrapper, so you don't need to install
Gradle. Download the models once:

```bash
ollama pull gemma4:e2b
ollama pull embeddinggemma    # embeddings: module 2's experiments, and module 9 on
```

Every project's own README lists its commands. For example, after module 9:

```bash
cd code/module-09
docker compose up -d
./gradlew bootRun
```

Modules 1 to 5 are a plain Java application: use `./gradlew run` instead of `./gradlew bootRun`.
`./gradlew test` never calls the model, but it needs Docker from module 9 on.

The projects use the same ports, so run `docker compose down` in one folder before you start another.

The passwords in these projects are for running on your own machine. Never use them anywhere else.
