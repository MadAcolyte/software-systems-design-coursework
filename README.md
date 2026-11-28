# Start backend (MySQL + API) in Docker
docker compose --env-file backend/.env up --build

# Start desktop app (needs JDK 21, connects to the backend on localhost:8080)
.\mvnw.cmd -pl desktop javafx:run
