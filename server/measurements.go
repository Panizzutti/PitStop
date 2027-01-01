package main

type lifetime struct {
	KM     *float64 `json:"km"`
	Liters *float64 `json:"liters"`
}

type motion struct {
	KM        float64 `json:"km"`
	MeteredKM float64 `json:"meteredKm"`
	Liters    float64 `json:"liters"`
}

type fuelMeter struct {
	FullID string   `json:"fullId"`
	Tank   int      `json:"tank"`
	Liters *float64 `json:"liters"`
}

type filterReading struct {
	Soot        *float64 `json:"sootG"`
	Open        *float64 `json:"openGL"`
	Closed      *float64 `json:"closedGL"`
	Pressure    *float64 `json:"pressureMbar"`
	Since       *float64 `json:"sinceKm"`
	Mean        *float64 `json:"mean10Km"`
	Ash         *float64 `json:"ashPercent"`
	Requested   *bool    `json:"requested"`
	Allowed     *bool    `json:"allowed"`
	Running     *bool    `json:"running"`
	Active      *bool    `json:"active"`
	Threshold   *float64 `json:"threshold"`
	Average     *float64 `json:"averageKm"`
	Minutes     *float64 `json:"averageMinutes"`
	Inlet       *float64 `json:"inletC"`
	Outlet      *float64 `json:"outletC"`
	PSAPressure *bool    `json:"psaPressure"`
	PreCatIn    *float64 `json:"preCatInC"`
	PreCatOut   *float64 `json:"preCatOutC"`
	DeNox       *float64 `json:"deNoxC"`
	EGT1        *float64 `json:"egt1C"`
	EGT2        *float64 `json:"egt2C"`
	EGT3        *float64 `json:"egt3C"`
	EGT4        *float64 `json:"egt4C"`
	SootLittle  *bool    `json:"sootLittleEndian"`
}

func (f *filterReading) valid() bool {
	return f == nil || *f != (filterReading{}) &&
		within(f.Soot, 0, 512) && within(f.Open, 0, 64) && within(f.Closed, 0, 64) &&
		within(f.Pressure, -32768, 32767) && within(f.Since, 0, 4096) && within(f.Mean, 0, 4096) &&
		within(f.Ash, 0, 100) && within(f.Threshold, 0, 100) && within(f.Average, 0, 65535) &&
		within(f.Minutes, 0, 65535) && within(f.Inlet, -40, 6513.5) && within(f.Outlet, -40, 6513.5) &&
		within(f.PreCatIn, -60, 1300) && within(f.PreCatOut, -60, 1300) && within(f.DeNox, -60, 1300) &&
		within(f.EGT1, -40, 6513.5) && within(f.EGT2, -40, 6513.5) &&
		within(f.EGT3, -40, 6513.5) && within(f.EGT4, -40, 6513.5) &&
		(f.SootLittle == nil || f.Soot != nil) &&
		(f.Active == nil || f.Running != nil && *f.Running) && (f.PSAPressure == nil || f.Pressure != nil)
}

func (p point) validTrip(source string) bool {
	if m := p.Lifetime; m != nil && (m.KM == nil || m.Liters == nil || !within(m.KM, 0, 429496729.4) || !within(m.Liters, 0, 42949672.94)) {
		return false
	}
	if !p.Filter.valid() {
		return false
	}
	if m := p.Motion; m != nil && (m.KM < 0 || m.KM > 1e6 || m.MeteredKM < 0 || m.MeteredKM > m.KM || m.Liters < 0 || m.Liters > 1e6) {
		return false
	}
	if m := p.Measured; m != nil && (source != "ODO" || m.Liters == nil || !within(m.Liters, 0, 1e6) || m.Tank < 1 || m.Tank > 99 || !idPattern.MatchString(m.FullID)) {
		return false
	}
	switch source {
	case "GPS":
		return p.Motion != nil && p.Motion.MeteredKM == 0 && p.Motion.Liters == 0 && p == (point{At: p.At, Motion: p.Motion})
	case "ODO":
		return p.Odometer != nil && p == (point{At: p.At, Odometer: p.Odometer, Measured: p.Measured})
	default:
		return true
	}
}
