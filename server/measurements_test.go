package main

import (
	"strings"
	"testing"
)

func TestPartialFillLevel(t *testing.T) {
	const data = `{"schema":1,"vehicles":[{"id":"c","name":"Demo","units":"METRIC","currency":"EUR"}],
        "fills":[{"id":"f","car":"c","date":"2026-03-20","km":4500,"liters":12.5,"tank":1,
        "full":false,"measure":"L","tankAfterL":31.5,"fuelioType":201}],"costs":[],"drives":[]}`
	if !validBook([]byte(data)) {
		t.Fatal("partial fill rejected")
	}
	for _, bad := range [][2]string{
		{`"full":false`, `"full":true`},
		{`"measure":"L"`, `"measure":"kg"`},
		{`"tankAfterL":31.5`, `"tankAfterL":12`},
		{`"tankAfterL":31.5`, `"tankAfterL":-1`},
		{`"fuelioType":201`, `"fuelioType":0`},
	} {
		if validBook([]byte(strings.Replace(data, bad[0], bad[1], 1))) {
			t.Errorf("accepted %s", bad[1])
		}
	}
}

func TestTripAndDPFCompatibility(t *testing.T) {
	const data = `{"schema":1,"vehicles":[{"id":"car","name":"Grandland","units":"METRIC","seedL100":6.2,"currency":"EUR"}],
        "fills":[{"id":"a","car":"car","date":"2026-03-20","at":1200,"km":1200,"liters":34.1,"tank":1,"full":true}],
        "costs":[],"drives":[
        {"id":"gps","car":"car","source":"GPS","samples":[{"at":1500,"motion":{"km":0}},{"at":2000,"motion":{"km":0.001}}]},
        {"id":"o","car":"car","source":"ODO","samples":[{"at":1501,"odometer":1200.1,"measured":{"fullId":"a","tank":1,"liters":0.5}}]},
        {"id":"can","car":"car","source":"WIFI","samples":[{"at":1502,"lifetime":{"km":1200.1,"liters":50.4},
        "filter":{"sootG":12.5,"openGL":3.25,"closedGL":2.25,"pressureMbar":-1,"sinceKm":208.5,"mean10Km":400,
        "ashPercent":6.25,"running":false,"requested":true,"allowed":true,"inletC":450,"outletC":435,"preCatInC":560.8,"preCatOutC":515,"deNoxC":389,
        "egt1C":470,"egt2C":460,"egt3C":405,"egt4C":365,"sootLittleEndian":false,"threshold":76,"psaPressure":true}}]}]}`
	if !validBook([]byte(data)) || !validBook([]byte(emptyBook)) {
		t.Fatal("valid log rejected")
	}
	for _, bad := range [][2]string{
		{`"sootG":12.5`, `"sootG":-1`},
		{`"openGL":3.25`, `"openGL":129`},
		{`"ashPercent":6.25`, `"ashPercent":106.25`},
		{`"preCatInC":560.8`, `"preCatInC":1900`},
		{`"preCatOutC":515`, `"preCatOutC":-273.14`},
		{`"deNoxC":389`, `"deNoxC":-987`},
		{`"egt2C":460`, `"egt2C":-45`},
		{`"sootG":12.5,`, ``},
		{`"requested":true`, `"active":true`},
		{`"threshold":76`, `"threshold":-1`},
		{`"at":1500`, `"at":1500,"lat":45`},
		{`"km":0.001`, `"km":0,"liters":5`},
		{`"km":0.001`, `"km":0,"meteredKm":1`},
		{`"seedL100":6.2`, `"seedL100":0`},
		{`"at":1200`, `"at":0`},
		{`"liters":50.4`, `"liters":-0.1`},
		{`"fullId":"a"`, `"fullId":""`},
		{`"source":"ODO"`, `"source":"BT"`},
	} {
		if validBook([]byte(strings.Replace(data, bad[0], bad[1], 1))) {
			t.Errorf("accepted %s", bad[1])
		}
	}
}
