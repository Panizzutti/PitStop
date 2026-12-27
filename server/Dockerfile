FROM golang:1.26-alpine AS build
WORKDIR /src
COPY go.mod *.go ./
COPY web/ ./web/
RUN CGO_ENABLED=0 go test ./... && CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /pitstop-server .

FROM scratch
COPY --from=build /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
COPY --from=build /pitstop-server /pitstop-server
USER 65532:65532
ENTRYPOINT ["/pitstop-server", "-dir", "/data", "-listen", "0.0.0.0:8787"]
