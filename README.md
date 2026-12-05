# Group Chat

A client-server group chat application written in Java, using TCP sockets and a Swing GUI. It was built as a group coursework project for the COMP1549 module at university.

The brief was to simulate a networked group chat where members can join, talk to everyone or to one person privately, see who else is in the group, and keep working when members leave. One member acts as the group coordinator: the first person to join takes the role, and if they leave, the server hands it to the next longest-serving member.

## Features

- Members join with a unique ID, the server IP and the port. Duplicate or invalid IDs are rejected.
- The first member becomes coordinator. Everyone who joins later is told who the coordinator is.
- If the coordinator quits or their connection drops, the longest-serving remaining member is promoted and everyone is notified.
- The coordinator pings the server every 20 seconds to show the group is still active.
- Broadcast messages to the whole group, with UK timestamps.
- Private messages to a single member with `/pm <ID> <message>`.
- A member directory listing everyone's ID, IP address, port and role.
- Join and leave notifications for the rest of the group.

## How it works

```
src/main/java/groupchat/
├── server/
│   ├── ChatServer.java          accepts connections, tracks members, routes messages
│   └── ClientHandler.java       one thread per connected client
├── client/
│   ├── ChatClient.java          socket connection, reader thread, heartbeat
│   └── ChatGUI.java             Swing login screen and chat window
├── coordinator/
│   └── CoordinatorManager.java  coordinator election rule
└── model/
    └── Message.java             protocol prefixes and message builders
```

- The server accepts connections and starts a `ClientHandler` thread for each one. Shared state lives in a `ConcurrentHashMap` plus a lock around the join order and the coordinator ID.
- Each message is one line with a type prefix, such as `JOIN:`, `MSG:`, `PM:`, `DIRECTORY:`, `PING:` or `NEW_COORDINATOR:`. All prefixes are defined in `Message`.
- `ChatServer` uses the Singleton pattern so every handler works with the same member list.
- `ChatGUI` registers as a listener on `ChatClient`, so the networking code doesn't depend on Swing.

## Running it

You need JDK 17 or newer.

### With Maven

```bash
mvn test        # run the tests
mvn package     # build target/group-chat-1.0.jar
```

Start the server, which uses port 9999 by default:

```bash
java -cp target/group-chat-1.0.jar groupchat.server.ChatServer 9999
```

Then start a client in another terminal. Start more than one to see the group features:

```bash
java -cp target/group-chat-1.0.jar groupchat.client.ChatGUI
```

### Without Maven

```bash
javac -d out $(find src/main -name "*.java")
java -cp out groupchat.server.ChatServer
java -cp out groupchat.client.ChatGUI
```

## Tests

`src/test/java/groupchat/ChatAppTest.java` uses JUnit 5. Most of the tests start a real server and connect raw sockets to it as clients. They check that:

1. the first member becomes coordinator
2. a broadcast reaches every member
3. a private message reaches only its target
4. a new coordinator is elected when the coordinator disconnects
5. `CoordinatorManager` picks the longest-serving member
6. a duplicate ID is rejected without removing the original member
