"use strict";

const $ = id => document.getElementById(id);
const labels = [...document.querySelectorAll("[data-it]")];
for (const el of labels) el.dataset.en = el.textContent;
let it = navigator.language.startsWith("it");
let book = null;
let token = "";
let events = [];
let page = 0;
let version = 0;
let stationVehicle = "";
const t = (en, italian) => it ? italian : en;
const locale = () => t("en-GB", "it-IT");
const number = n => new Intl.NumberFormat(locale(), { maximumFractionDigits: 2 }).format(n);
const date = d => new Date(d).toLocaleDateString(locale(), { dateStyle: "medium", timeZone: "UTC" });
const element = (name, value) => {
  const node = document.createElement(name);
  if (value !== undefined) node.textContent = value;
  return node;
};

function language() {
  const lang = t("en", "it");
  document.documentElement.lang = lang;
  for (const el of labels) el.textContent = el.dataset[lang];
  $("lang").textContent = t("IT", "EN");
  $("lang").lang = t("it", "en");
  $("status").textContent = "";
  if (book) render();
}

function lock() {
  version++;
  token = "";
  $("token").value = "";
  book = null;
  events = [];
  stationVehicle = "";
  for (const id of ["totals", "session", "months", "sensors", "events", "vehicles", "stations", "station-summary", "status"])
    $(id).replaceChildren();
  $("page").hidden = $("leave").hidden = true;
  $("lock").hidden = false;
  $("reload").disabled = $("login").querySelector("button").disabled = false;
}

async function refresh() {
  const expected = ++version;
  const access = token || $("token").value.trim();
  $("token").value = "";
  $("status").textContent = t("Opening…", "Apertura…");
  $("reload").disabled = $("login").querySelector("button").disabled = true;
  try {
    const response = await fetch("./api/v1/book", {
      headers: { Authorization: "Bearer " + access },
      credentials: "omit", cache: "no-store", redirect: "error"
    });
    if (expected !== version) return;
    if (response.status === 401) {
      lock();
      $("status").textContent = t("Check the access token.", "Verifica il token.");
      return;
    }
    if (!response.ok) throw new Error();
    const data = await response.json();
    if (expected !== version) return;
    if (data.schema !== 1 || !Array.isArray(data.vehicles)) throw new Error();
    const selected = $("vehicles").value;
    book = data;
    token = access;
    $("vehicles").replaceChildren(...book.vehicles.map(v => new Option(v.name, v.id)));
    if (book.vehicles.some(v => v.id === selected)) $("vehicles").value = selected;
    $("status").textContent = "";
    $("page").hidden = $("leave").hidden = false;
    $("lock").hidden = true;
    render();
  } catch {
    if (expected === version) $("status").textContent = t("Could not load the logbook.", "Errore durante il caricamento.");
  } finally {
    if (expected === version) $("reload").disabled = $("login").querySelector("button").disabled = false;
  }
}

function chart(items, money) {
  const now = new Date();
  const values = Array.from({ length: 6 }, (_, index) => {
    const d = new Date(Date.UTC(now.getFullYear(), now.getMonth() - 5 + index, 1));
    const key = d.toISOString().slice(0, 7);
    const group = items.filter(item => item.date.startsWith(key));
    const sum = fuel => group.filter(i => (i.liters != null) === fuel).reduce((n, i) => n + (i.cents || 0), 0);
    return { label: d.toLocaleDateString(locale(), { month: "short", timeZone: "UTC" }), fuel: sum(true), cost: sum(false) };
  });
  const max = Math.max(1, ...values.map(i => i.fuel + i.cost));
  function svg(name, attrs, value) {
    const el = document.createElementNS("http://www.w3.org/2000/svg", name);
    for (const [k,v] of Object.entries(attrs)) el.setAttribute(k, v);
    if (value !== undefined) el.textContent = value;
    return el;
  }
  const graph = svg("svg", { viewBox: "0 0 432 185", role: "img", "aria-label": values.map(i =>
    i.label + " " + money(i.fuel + i.cost)).join(", ") });
  const text = (x, y, value) => svg("text", { x, y, "text-anchor": "middle", fill: "#bdd1de", "font-size": 13 }, value);
  values.forEach((v, index) => {
    const x = 36 + index * 72;
    const h = (v.fuel + v.cost) / max * 122;
    const bar = svg("g", {});
    bar.append(svg("title", {}, v.label + " · " + money(v.fuel) + " + " + money(v.cost)));
    bar.append(svg("rect", { x: x-15, y: 151-h, width: 30, height: h, fill: "#ff9067", rx: 5 }));
    const fuel = v.fuel / max * 122;
    bar.append(svg("rect", { x: x-15, y: 151-fuel, width: 30, height: fuel, fill: "#65ebc6", rx: 5 }));
    bar.append(text(x, 142-h, number(Math.round((v.fuel + v.cost)/100))), text(x, 174, v.label));
    graph.append(bar);
  });
  $("months").replaceChildren(graph);
}

function render() {
  const car = book.vehicles.find(v => v.id === $("vehicles").value);
  $("garage").hidden = $("vehicles").disabled = !car;
  $("empty").hidden = !!car;
  if (!car) {
    stationVehicle = "";
    events = [];
    for (const id of ["totals", "session", "months", "sensors", "events", "stations", "station-summary"])
      $(id).replaceChildren();
    return;
  }
  const metric = car.units === "METRIC";
  const km = metric ? 1 : 1.609344;
  const dist = n => n == null ? "—" : number(n/km) + (metric ? " km" : " mi");
  const inUS = car.units === "US";
  const inUK = car.units === "UK";
  const volume = row => {
    if (row.liters == null) return "—";
    if (row.measure && row.measure !== "L") return number(row.liters) + " " + row.measure;
    return number(row.liters/(inUS ? 3.785411784 : inUK ? 4.54609 : 1)) + (inUS ? " gal US" : inUK ? " gal UK" : " L");
  };
  const cur = new Intl.NumberFormat(locale(), { style: "currency", currency: car.currency });
  const money = n => n == null ? "—" : cur.format(n/100);
  const own = i => i.car === car.id;
  const fills = book.fills.filter(own);
  const costs = book.costs.filter(own);
  const drives = book.drives.filter(own).sort((a,b) => b.samples[0].at-a.samples[0].at);
  const drive = drives.find(d => !["GPS","ODO"].includes(d.source));
  const sample = drive?.samples.at(-1);
  const items = [...fills,...costs].sort((a,b) => b.date.localeCompare(a.date) || (b.km||0)-(a.km||0));
  const sum = rows => money(rows.reduce((n, row) => n + (row.cents || 0),0));
  let odo = items.reduce((largest, i) => i.km == null ? largest : Math.max(largest ?? 0, i.km), null);
  for (const d of drives) for (const s of d.samples) if (s.odometer != null) odo = Math.max(odo || 0, s.odometer);
  const tile = (key, value) => {
    const item = element("div");
    item.className = "tile";
    item.append(element("span",key), element("strong",value));
    return item;
  };
  $("totals").replaceChildren(
    tile(t("Odometer","Contachilometri"), dist(odo)),
    tile(t("Fuel spending","Spesa carburante"), sum(fills)),
    tile(t("Other costs","Altre spese"), sum(costs))
  );
  chart(items, money);
  $("sensors").replaceChildren();
  $("session").textContent = !sample ? t("No sessions yet.", "Nessuna sessione.") :
    new Date(sample.at).toLocaleString(locale()) + " · " + drive.source;
  if (sample) {
    function sensor(label, value, suffix) {
      if (value != null) $("sensors").append(element("dt", label), element("dd", number(value) + " " + suffix));
    }
    sensor(t("Engine","Motore"),sample.rpm,"rpm");
    sensor(t("Coolant","Refrigerante"),sample.coolant,"°C");
    sensor(t("Battery","Batteria"),sample.volts,"V");
    sensor(t("Fuel level","Carburante"),sample.tank,"%");
    sensor(t("Oil","Olio"),sample.oil,"°C");
    const dpf = sample.filter;
    if (dpf) {
      sensor(t("DPF soot","Fuliggine DPF"),dpf.sootG,"g");
      sensor(t("Soot · open loop","Fuliggine · anello aperto"),dpf.openGL,"g/L");
      sensor(t("Soot · closed loop","Fuliggine · anello chiuso"),dpf.closedGL,"g/L");
      sensor(t("DPF pressure drop","Pressione differenziale DPF"),dpf.pressureMbar,"mbar");
      sensor(t("Since regeneration","Dalla rigenerazione"),dpf.sinceKm == null ? null : dpf.sinceKm/km,metric ? "km" : "mi");
      sensor(t("Last 10 · mean","Media ultime 10"),dpf.mean10Km == null ? null : dpf.mean10Km/km,metric ? "km" : "mi");
      sensor(t("DPF ash","Ceneri DPF"),dpf.ashPercent,"%");
      sensor(t("DPF inlet","Ingresso DPF"),dpf.inletC,"°C");
      sensor(t("DPF outlet","Uscita DPF"),dpf.outletC,"°C");
      for (const [label, value] of [[t("Regeneration requested","Rigenerazione richiesta"),dpf.requested],
          [t("Regeneration permitted","Rigenerazione consentita"),dpf.allowed],
          [t("Regeneration in progress","Rigenerazione in corso"),dpf.running]]) {
        if (value != null) $("sensors").append(element("dt",label),element("dd",value ? t("Yes","Sì") : "No"));
      }
    }
    if (drive.codes) $("sensors").append(element("dt","DTC"), element("dd", drive.codes.join(" · ") || t("None","Nessuno")));
  }
  // Match by station ID even when two sites use the same name or a brand changes.
  // Never send this filter or a station lookup to another service.
  const stations = $("stations");
  const selected = stationVehicle === car.id ? stations.value : "";
  stationVehicle = car.id;
  const siteLabel = id => /^[0-9]+$/.test(id) ? "MIMIT · " + id : t("Saved station","Impianto salvato");
  const sites = new Map();
  for (const i of items) {
    if (i.stationId && !sites.has(i.stationId))
      sites.set(i.stationId,[siteLabel(i.stationId),i.station].filter(Boolean).join(" · "));
  }
  $("station-filter").hidden = !sites.size;
  const opts = [new Option(t("All entries","Tutte le voci"),"")];
  const byName = new Intl.Collator(locale(), {numeric:true});
  for (const [id,label] of [...sites].sort((a,b) => byName.compare(a[1],b[1])))
    opts.push(new Option(label,id));
  stations.replaceChildren(...opts);
  if (sites.has(selected)) stations.value = selected;
  const rows = stations.value ? items.filter(i => i.stationId === stations.value) : items;
  const summary = $("station-summary");
  summary.hidden = !stations.value;
  summary.textContent = "";
  if (stations.value) {
    const stops = new Set(rows.map(i => i.stop ? "s-" + i.stop : "f-" + i.id));
    const known = rows.filter(i => i.cents != null);
    const expense = !known.length ? "—" : sum(known);
    const partial = known.length < rows.length ? t(" (incomplete)"," (parziale)") : "";
    summary.textContent = [
      number(stops.size) + " " + (stops.size === 1 ? t("stop","sosta") : t("stops","soste")),
      number(rows.length) + " " + (rows.length === 1 ? t("purchase","acquisto") : t("purchases","acquisti")),
      expense + partial
    ].join(" · ");
  }
  page = 0;
  events = rows.map(i => () => {
    const row = element("tr");
    const what = element("td",i.title || i.fuel || t("Fill-up","Rifornimento"));
    what.append(element("small",i.station || i.category || ""));
    if (i.tankAfterL != null) {
      what.append(element("small",t("After filling","Dopo il rabbocco") + " · " + volume({liters:i.tankAfterL})));
    }
    if (i.stationId) {
      const label = element("small",siteLabel(i.stationId));
      label.className = "station-id";
      what.append(label);
    }
    row.append(element("td",date(i.date)),what,element("td",dist(i.km)),element("td",volume(i)),element("td",money(i.cents)));
    return row;
  });
  $("events").replaceChildren();
  more();
}

function more() {
  $("events").append(...events.slice(page, page + 40).map(fn => fn()));
  page += 40;
  $("more").hidden = page >= events.length;
}

$("login").onsubmit = event => { event.preventDefault(); refresh(); };
$("lang").onclick = () => { it = !it; language(); };
$("leave").onclick = lock;
$("reload").onclick = refresh;
$("vehicles").onchange = render;
$("stations").onchange = render;
$("more").onclick = more;
$("download").onclick = () => {
  if (!book) return;
  const link = document.createElement("a");
  link.download = "PitStop-" + new Date().toISOString().slice(0,10) + ".json";
  link.href = URL.createObjectURL(new Blob([JSON.stringify(book)], {type:"application/json"}));
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 5000);
};
window.addEventListener("pagehide", lock);
language();
