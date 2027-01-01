FROM golang:1.26.12-bookworm AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download && go mod verify
COPY main.go .
RUN --mount=type=cache,target=/root/.cache/go-build CGO_ENABLED=0 go build -trimpath -o /driver .
FROM scratch
COPY --from=build /driver /driver
USER 65532:65532
ENTRYPOINT ["/driver"]
