// Synthetic clients for a disposable, private Compose network. No remote target flag.
package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"sort"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/gorilla/websocket"
)

var api = "http://app:8080/api/"
var endpoint = "ws://app:8080/ws/websocket"

const rounds = 10

var client = &http.Client{
	Timeout:       15 * time.Second,
	Transport:     &http.Transport{MaxConnsPerHost: 48, MaxIdleConnsPerHost: 48, IdleConnTimeout: 30 * time.Second},
	CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse },
}
var buffers sync.Pool
var dialer = websocket.Dialer{HandshakeTimeout: 15 * time.Second, ReadBufferSize: 1024, WriteBufferSize: 512, WriteBufferPool: &buffers}
var secure bool
var verifiedHTTP, verifiedWS atomic.Int64

// Route only to the isolated Caddy service. Keep localhost for SNI, certificate
// validation and browser-style Origin checks. Trust only this run's public CA.
func configureHTTPS() {
	pem, err := io.ReadAll(io.LimitReader(os.Stdin, 16384))
	roots := x509.NewCertPool()
	check(err == nil && roots.AppendCertsFromPEM(pem), "missing test CA")
	tlsConfig := &tls.Config{RootCAs: roots, ServerName: "localhost", MinVersion: tls.VersionTLS12}
	dial := func(ctx context.Context, network, addr string) (net.Conn, error) {
		return (&net.Dialer{Timeout: 10 * time.Second}).DialContext(ctx, "tcp", "web:443")
	}
	transport := client.Transport.(*http.Transport)
	transport.DialContext = dial
	transport.TLSClientConfig = tlsConfig
	// Bound pooled HTTPS concurrency independently of long-lived WSS sockets.
	transport.MaxConnsPerHost = 64
	transport.MaxIdleConnsPerHost = 64
	dialer.NetDialContext = dial
	dialer.TLSClientConfig = tlsConfig.Clone()
	api = "https://localhost/api/"
	endpoint = "wss://localhost/ws/websocket"
	handshakes = make(chan struct{}, 32)
	secure = true
}

var connected, events, receipts, finished, presence, started, closed atomic.Int64
var mu sync.Mutex
var samples = map[string][]int64{}
var peak atomic.Int64
var seats int
var handshakes = make(chan struct{}, 96)

func record(key string, ms int64) {
	mu.Lock()
	samples[key] = append(samples[key], ms)
	mu.Unlock()
}
func progress() {
	fmt.Printf("clients=%d starts=%d peakRooms=%d events=%d receipts=%d presence=%d reviews=%d\n",
		connected.Load(), started.Load(), peak.Load(), events.Load(), receipts.Load(), presence.Load(), finished.Load())
}
func check(ok bool, cause string) {
	if !ok {
		progress()
		log.Fatal(cause)
	}
}
func errTimeout(err error) bool {
	t, ok := err.(interface{ Timeout() bool })
	return ok && t.Timeout()
}
func call(path, body, token string, status int, dst any) {
	method := "GET"
	if body != "" {
		method = "POST"
	}
	req, err := http.NewRequest(method, api+path, strings.NewReader(body))
	check(err == nil, "request creation failed")
	if body != "" {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	if secure {
		req.Header.Set("Origin", "https://localhost")
	}
	start := time.Now()
	res, err := client.Do(req)
	if err != nil {
		progress()
		log.Fatalf("%s transport error (%T), deadline exceeded=%t", method, err, errTimeout(err))
	}
	defer res.Body.Close()
	if secure {
		check(res.TLS != nil && len(res.TLS.VerifiedChains) > 0 && res.Header.Get("Strict-Transport-Security") != "", "unverified HTTPS response")
		verifiedHTTP.Add(1)
	}
	if res.StatusCode != status {
		var e struct{ Error string }
		json.NewDecoder(res.Body).Decode(&e)
		switch e.Error {
		case "ROOM_CAPACITY", "NOT_READY", "BUSY", "DRAINING", "TOO_MANY_REQUESTS", "MEMBERSHIP_REQUIRED", "GAME_ALREADY_STARTED":
		default:
			e.Error = "request failed"
		}
		progress()
		log.Fatalf("%s HTTP %d %s", method, res.StatusCode, e.Error)
	}
	if dst == nil {
		_, err = io.Copy(io.Discard, res.Body)
	} else {
		err = json.NewDecoder(res.Body).Decode(dst)
		// Consume the final gzip/chunked bytes so the transport can reuse TLS.
		if err == nil {
			_, err = io.Copy(io.Discard, res.Body)
		}
	}
	check(err == nil, "invalid API response")
	elapsed := time.Since(start).Milliseconds()
	switch {
	case path == "rooms":
		record("create", elapsed)
	case strings.HasSuffix(path, "/join"):
		record("join", elapsed)
	case strings.HasSuffix(path, "/presence"):
		record("presence", elapsed)
	}
}

type member struct{ RoomCode, PlayerID, Token string }
type event struct {
	Event, SessionID, CommandID, Phase string
	Reason                             string
	Accepted                           bool
	Deadline, Revision, ServerTime     int64
	CurrentRound                       int
	CurrentQuestion                    struct{ ClueWord, Answer string }
}
type room struct {
	host        member
	start       atomic.Int64
	open, ended sync.Once
}

func (r *room) begin() {
	started.Add(1)
	n := started.Load() - closed.Load()
	for {
		p := peak.Load()
		if n <= p || peak.CompareAndSwap(p, n) {
			break
		}
	}
}
func (m member) heartbeat(done <-chan struct{}, i int) {
	delay := time.NewTimer(time.Duration(5000+i*73%15000) * time.Millisecond)
	defer delay.Stop()
	for {
		select {
		case <-done:
			return
		case <-delay.C:
			call("rooms/"+m.RoomCode+"/presence", "{}", m.Token, 200, nil)
			presence.Add(1)
			delay.Reset(time.Duration(12000+i*71%8000) * time.Millisecond)
		}
	}
}
func (m member) review(id string, picks [rounds]int, index int) {
	var result struct {
		SessionID string
		Grid      [][]string
		Questions []struct{ Answer string }
		Attempts  []struct {
			Round, CellIndex, Points int
			Correct                  bool
		}
		Scores []struct {
			PlayerID                       string
			TotalScore, CorrectCount, Rank int
			BingoAchieved                  bool
		}
	}
	t := time.Now()
	call("game/"+m.RoomCode+"/results", "", m.Token, 200, &result)
	record("results", time.Since(t).Milliseconds())
	check(result.SessionID == id && len(result.Scores) == seats && len(result.Attempts) == rounds && len(result.Questions) == rounds, "incomplete review")
	cells := make([]string, 0, 20)
	for _, row := range result.Grid {
		cells = append(cells, row...)
	}
	check(len(cells) == 20, "invalid grid")
	points, correct, found := 0, 0, false
	for i, a := range result.Attempts {
		check(a.Round == i+1 && a.CellIndex == picks[i] && a.Correct == (cells[picks[i]] == result.Questions[i].Answer), "private attempt mismatch")
		if a.Correct {
			correct++
		}
		points += a.Points
	}
	for _, s := range result.Scores {
		if s.PlayerID != m.PlayerID {
			continue
		}
		rank := 1
		for _, other := range result.Scores {
			if other.TotalScore > s.TotalScore {
				rank++
			}
		}
		if s.BingoAchieved {
			points += 200
		}
		check(s.TotalScore == points && s.CorrectCount == correct && s.Rank == rank, "ranking mismatch")
		found = true
	}
	check(found, "missing score")
	if secure && index%seats == 0 {
		// The first seat is the host. Rebuild every learner's deterministic
		// selection independently from the board and verify the class totals.
		var report struct {
			SessionID  string
			Suppressed bool
			Learners   int
			Rounds     []struct{ Round, Correct, Skipped int }
		}
		start := time.Now()
		call("game/"+m.RoomCode+"/insights", "", m.Token, 200, &report)
		record("insights", time.Since(start).Milliseconds())
		check(report.SessionID == id && !report.Suppressed && report.Learners == seats-1 && len(report.Rounds) == rounds, "incomplete class report")
		for i, row := range report.Rounds {
			right := 0
			for seat := 1; seat < seats; seat++ {
				if cells[((i+1)*7+index+seat)%20] == result.Questions[i].Answer {
					right++
				}
			}
			check(row.Round == i+1 && row.Correct == right && row.Skipped == 0, "class totals mismatch")
		}
	}
	finished.Add(1)
}
func uuid() string {
	var b [16]byte
	_, err := rand.Read(b[:])
	check(err == nil, "ID generation failed")
	b[6] = b[6]&15 | 64
	b[8] = b[8]&63 | 128
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[:4], b[4:6], b[6:8], b[8:10], b[10:])
}
func (m member) play(r *room, i int, ready, completed *sync.WaitGroup) {
	defer completed.Done()
	headers := http.Header{}
	if secure {
		headers.Set("Origin", "https://localhost")
	}
	start := time.Now()
	ws, response, err := dialer.Dial(endpoint, headers)
	if err != nil {
		progress()
		if response != nil {
			log.Fatalf("WS handshake failed with HTTP %d", response.StatusCode)
		}
		log.Fatalf("WS handshake failed (%T)", err)
	}
	defer ws.Close()
	if secure {
		conn, ok := ws.UnderlyingConn().(*tls.Conn)
		check(ok && len(conn.ConnectionState().VerifiedChains) > 0, "unverified WSS socket")
		verifiedWS.Add(1)
	}
	record("handshake", time.Since(start).Milliseconds())
	ws.SetReadLimit(32768)
	send := func(frame string) {
		ws.SetWriteDeadline(time.Now().Add(8 * time.Second))
		check(ws.WriteMessage(websocket.TextMessage, []byte(frame+"\x00")) == nil, "STOMP write failed")
	}
	read := func() []byte {
		_, frame, err := ws.ReadMessage()
		check(err == nil, "WebSocket disconnected")
		return frame
	}
	send("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer " + m.Token + "\n\n")
	ws.SetReadDeadline(time.Now().Add(20 * time.Second))
	check(bytes.HasPrefix(read(), []byte("CONNECTED")), "CONNECT refused")
	send("SUBSCRIBE\nid:g\ndestination:/topic/game/" + m.RoomCode + "\n\n")
	send("SUBSCRIBE\nid:r\ndestination:/user/queue/receipts\n\n")
	done := make(chan struct{})
	var pulses sync.WaitGroup
	pulses.Add(1)
	go func() {
		defer pulses.Done()
		m.heartbeat(done, i)
	}()
	defer func() {
		close(done)
		pulses.Wait()
	}()
	connected.Add(1)
	<-handshakes
	ws.SetReadDeadline(time.Now().Add(15 * time.Minute))
	ready.Done()
	var session, pending string
	var revision, deadline int64
	var sent time.Time
	var picks [rounds]int
	picked := 0
	for {
		frame := read()
		now := time.Now()
		check(bytes.HasPrefix(frame, []byte("MESSAGE")), "unexpected STOMP frame")
		_, body, ok := bytes.Cut(frame, []byte("\n\n"))
		var e event
		check(ok && json.Unmarshal(bytes.TrimRight(body, "\x00\n"), &e) == nil, "invalid STOMP event")
		ws.SetReadDeadline(now.Add(25 * time.Second))
		if e.CommandID != "" {
			check(e.CommandID == pending, "receipt command mismatch")
			if !e.Accepted {
				switch e.Reason {
				case "BUSY", "ROUND_CLOSED", "NOT_READY", "INVALID_CELL", "ALREADY_ANSWERED", "INVALID_SESSION", "COMMAND_CONFLICT":
				default:
					e.Reason = "other"
				}
				progress()
				log.Fatalf("rejected receipt %s round=%d wait=%dms", e.Reason, picked, now.Sub(sent).Milliseconds())
			}
			record("receipt", now.Sub(sent).Milliseconds())
			receipts.Add(1)
			pending = ""
			continue
		}
		if e.Event == "GAME_STARTING" {
			check(session == "" && e.SessionID != "", "unexpected start")
			session = e.SessionID
			revision = e.Revision
			r.open.Do(r.begin)
			if e.Deadline == 0 {
				call("game/"+m.RoomCode+"/state", "", m.Token, 200, &e)
			}
			check(e.SessionID == session && e.Phase == "COUNTDOWN", "missed countdown")
			deadline = e.Deadline
			record("start", time.Now().UnixMilli()-r.start.Load())
			continue
		}
		check(session == e.SessionID && e.Revision == revision+1, "missed revision")
		events.Add(1)
		revision = e.Revision
		if e.Event == "GAME_END" {
			r.ended.Do(func() { closed.Add(1) })
			check(picked == rounds && pending == "", "missing final receipt")
			m.review(session, picks, i)
			return
		}
		if e.Event == "ROUND_ACTIVE" {
			record("signal", now.UnixMilli()-deadline)
			record("clue", now.UnixMilli()-e.Deadline+10000)
			record("scheduler", e.ServerTime-deadline)
			check(e.CurrentRound == picked+1 && e.CurrentQuestion.ClueWord != "" && e.CurrentQuestion.Answer == "" && pending == "", "bad clue or missing receipt")
			cell := (e.CurrentRound*7 + i) % 20
			picks[picked] = cell
			picked++
			time.Sleep(time.Duration((i*977+e.CurrentRound*353)%3001) * time.Millisecond)
			pending = uuid()
			payload := fmt.Sprintf("{\"sessionId\":%q,\"round\":%d,\"cellIndex\":%d,\"commandId\":%q}", session, e.CurrentRound, cell, pending)
			sent = time.Now()
			send("SEND\ndestination:/app/game/" + m.RoomCode + "/answer\ncontent-type:application/json\n\n" + payload)
		} else {
			check(e.Event == "ROUND_END", "unknown phase")
		}
		deadline = e.Deadline
	}
}
func main() {
	if len(os.Args) == 4 && os.Args[3] == "--https" {
		configureHTTPS()
	} else if len(os.Args) != 3 {
		log.Fatal("expected room and player counts")
	}
	rooms, _ := strconv.Atoi(os.Args[1])
	seats, _ = strconv.Atoi(os.Args[2])
	check(rooms > 0 && rooms <= 500 && (seats == 20 || seats == 40), "invalid scale")
	go func() {
		for range time.Tick(15 * time.Second) {
			progress()
		}
	}()
	settings := fmt.Sprintf("{\"hostDisplayName\":\"Teacher\",\"difficulty\":\"HARD\",\"questionCount\":10,\"questionType\":\"SYNONYM\",\"maxPlayers\":%d,\"timePerQuestion\":10}", seats)
	groups := make([]room, rooms)
	var ready, completed sync.WaitGroup
	ready.Add(rooms * seats)
	completed.Add(rooms * seats)
	workers, spread := 12, 60*time.Second
	var admissions <-chan time.Time
	if secure {
		// Model a paced arrival, keeping every cold request in the sample.
		// Do not let a backlog of missed ticks cause a catch-up burst.
		workers, spread = 4, 90*time.Second
		ticker := time.NewTicker(6 * time.Millisecond)
		defer ticker.Stop()
		admissions = ticker.C
		fmt.Println("TLS ramp: 4 enrolling rooms, 6ms admission interval, 32 upgrades, up to 90s start spread")
	}
	slots := make(chan struct{}, workers)
	for n := range groups {
		slots <- struct{}{}
		go func(n int) {
			defer func() { <-slots }()
			r := &groups[n]
			for j := 0; j < seats; j++ {
				if admissions != nil {
					<-admissions
				}
				if j == 0 {
					call("rooms", settings, "", 201, &r.host)
				}
				m := r.host
				if j != 0 {
					call("rooms/"+r.host.RoomCode+"/join", fmt.Sprintf("{\"displayName\":\"Student%d\"}", j), "", 200, &m)
				}
				check(m.PlayerID != "" && m.Token != "" && m.RoomCode == r.host.RoomCode, "invalid member")
				handshakes <- struct{}{}
				go m.play(r, n*seats+j, &ready, &completed)
			}
		}(n)
	}
	ready.Wait()
	fmt.Println("All sockets connected")
	time.Sleep(1500 * time.Millisecond)
	var launching sync.WaitGroup
	step := min(300*time.Millisecond, spread/time.Duration(rooms))
	for n := range groups {
		r := &groups[n]
		launching.Add(1)
		go func() {
			defer launching.Done()
			r.start.Store(time.Now().UnixMilli())
			call("rooms/"+r.host.RoomCode+"/start", "{}", r.host.Token, 202, nil)
		}()
		time.Sleep(step)
	}
	launching.Wait()
	completed.Wait()
	progress()
	expected := int64(rooms * seats * rounds)
	check(peak.Load() == int64(rooms) && receipts.Load() == expected && events.Load() == expected*2 && finished.Load() == int64(rooms*seats), "incomplete or non-overlapping games")
	if secure {
		check(verifiedWS.Load() == int64(rooms*seats) && verifiedHTTP.Load() == int64(rooms*(2*seats+2))+presence.Load(), "missing TLS verifications")
		fmt.Printf("Verified HTTPS requests=%d WSS sockets=%d reports=%d\n", verifiedHTTP.Load(), verifiedWS.Load(), rooms)
	}
	mu.Lock()
	defer mu.Unlock()
	operations := []string{"start", "scheduler", "signal", "clue", "receipt", "results", "create", "join", "handshake", "presence"}
	if secure {
		operations = append(operations, "insights")
	}
	for _, key := range operations {
		a := samples[key]
		sort.Slice(a, func(i, j int) bool { return a[i] < a[j] })
		q := func(p int) int64 { return a[(len(a)*p+99)/100-1] }
		fmt.Printf("%s n=%d p50=%d p95=%d p99=%d max=%d ms\n", key, len(a), q(50), q(95), q(99), q(100))
	}
	fmt.Println("All reviews, rankings and command receipts verified")
}
