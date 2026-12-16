// The ScalarDB Analytics Web UI. Every read and operation goes through the serve process's JSON
// API, which returns the CLI's own envelopes; this page owns no state transitions of its own.

const main = document.getElementById("main");

// ---- helpers ---------------------------------------------------------------------------------

function h(tag, attributes = {}, ...children) {
  const element = document.createElement(tag);
  for (const [name, value] of Object.entries(attributes)) {
    if (value === undefined || value === null || value === false) continue;
    if (name.startsWith("on")) element.addEventListener(name.slice(2), value);
    else if (name === "class") element.className = value;
    else element.setAttribute(name, value === true ? "" : value);
  }
  for (const child of children.flat()) {
    if (child === undefined || child === null || child === false) continue;
    element.append(child instanceof Node ? child : String(child));
  }
  return element;
}

class ApiError extends Error {
  constructor(envelope) {
    super(envelope.message || "Request failed");
    this.code = envelope.code;
  }
}

async function api(method, path, body) {
  const options = { method, headers: {} };
  if (body !== undefined) {
    options.headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(body);
  }
  const response = await fetch(path, options);
  const json = await response.json();
  if (!response.ok || json.schema === "scalardb-analytics/error") throw new ApiError(json);
  return json;
}

function query(parameters) {
  const search = new URLSearchParams();
  for (const [name, value] of Object.entries(parameters)) {
    if (value !== undefined && value !== null && value !== "") search.append(name, value);
  }
  const text = search.toString();
  return text ? "?" + text : "";
}

function shortUrn(urn) {
  if (!urn) return "";
  const parts = urn.split(":");
  return parts.length > 5 ? parts.slice(5).join(":") : urn;
}

function urnKind(urn) {
  const parts = (urn || "").split(":");
  return parts.length > 4 ? parts[4] : "";
}

function valueText(value) {
  if (value === undefined || value === null) return "";
  if (typeof value === "string") return value;
  return JSON.stringify(value, null, 2);
}

function json(value, label = "JSON") {
  return h("details", {}, h("summary", {}, label), h("pre", {}, JSON.stringify(value, null, 2)));
}

function status(text) {
  return h("span", { class: "status " + text }, text);
}

function errorBox(error) {
  return h("div", { class: "error" }, (error.code ? error.code + ": " : "") + error.message);
}

function render(...children) {
  main.replaceChildren(...children.flat(Infinity).filter((child) => child !== null && child !== undefined && child !== false));
}

// ---- agent text ------------------------------------------------------------------------------

// Renders the Markdown subset agents write (headings, lists, tables, code, bold) as DOM nodes,
// never as HTML, so nothing the agent writes can inject markup.
function inline(text) {
  const nodes = [];
  const pattern = /(`[^`]+`|\*\*[^*]+\*\*)/g;
  let last = 0;
  for (const match of text.matchAll(pattern)) {
    if (match.index > last) nodes.push(text.slice(last, match.index));
    const token = match[0];
    nodes.push(token.startsWith("`") ? h("code", {}, token.slice(1, -1)) : h("b", {}, token.slice(2, -2)));
    last = match.index + token.length;
  }
  if (last < text.length) nodes.push(text.slice(last));
  return nodes;
}

function cells(line) {
  return line.trim().replace(/^\|/, "").replace(/\|$/, "").split("|").map((cell) => cell.trim());
}

function markdown(text) {
  const lines = text.split("\n");
  const blocks = [];
  let index = 0;
  while (index < lines.length) {
    const line = lines[index];
    if (line.trim().startsWith("```")) {
      const code = [];
      index++;
      while (index < lines.length && !lines[index].trim().startsWith("```")) code.push(lines[index++]);
      index++;
      blocks.push(h("pre", { class: "code" }, code.join("\n")));
    } else if (/^#{1,6}\s/.test(line)) {
      blocks.push(h("div", { class: "md-heading" }, inline(line.replace(/^#+\s*/, ""))));
      index++;
    } else if (/^\s*\|/.test(line)) {
      const rows = [];
      while (index < lines.length && /^\s*\|/.test(lines[index])) rows.push(lines[index++]);
      const body = rows.filter((row) => !/^\s*\|[\s:|-]+\|\s*$/.test(row));
      blocks.push(
        h(
          "table",
          { class: "md-table" },
          body.map((row, rowIndex) =>
            h("tr", {}, cells(row).map((cell) => h(rowIndex === 0 ? "th" : "td", {}, inline(cell)))),
          ),
        ),
      );
    } else if (/^\s*([-*]|\d+\.)\s/.test(line)) {
      const items = [];
      while (index < lines.length && /^\s*([-*]|\d+\.)\s/.test(lines[index])) {
        const item = lines[index++];
        const depth = Math.floor(item.match(/^\s*/)[0].length / 2);
        items.push(h("li", { style: depth ? `margin-left:${depth * 16}px` : null }, inline(item.replace(/^\s*([-*]|\d+\.)\s/, ""))));
      }
      blocks.push(h("ul", {}, items));
    } else if (!line.trim()) {
      index++;
    } else {
      const paragraph = [];
      while (index < lines.length && lines[index].trim() && !/^(#|\s*\||\s*([-*]|\d+\.)\s|\s*```)/.test(lines[index])) {
        paragraph.push(lines[index++]);
      }
      blocks.push(h("p", {}, inline(paragraph.join("\n"))));
    }
  }
  return blocks;
}

function route() {
  const hash = location.hash.slice(1) || "/catalog";
  const [path, search] = hash.split("?");
  return { view: path.replace(/^\//, ""), parameters: Object.fromEntries(new URLSearchParams(search)) };
}

function link(view, parameters = {}) {
  return "#/" + view + query(parameters);
}

// ---- catalog ---------------------------------------------------------------------------------

function counts(c) {
  return h(
    "div",
    { class: "counts" },
    h("div", { class: "count" }, h("b", {}, c.confirmed), h("span", {}, "confirmed")),
    h("div", { class: "count" }, h("b", {}, c.awaitingReview), h("span", {}, "awaiting review")),
    h("div", { class: "count" }, h("b", {}, c.missingCorePredicates), h("span", {}, "missing core predicates")),
  );
}

function crumbs(p) {
  const parts = [h("a", { href: link("catalog") }, "Catalog")];
  if (p.source) parts.push(" / ", h("a", { href: link("catalog", { source: p.source }) }, p.source));
  if (p.namespace)
    parts.push(" / ", h("a", { href: link("catalog", { source: p.source, namespace: p.namespace }) }, p.namespace));
  if (p.table) parts.push(" / ", p.table);
  return h("div", { class: "crumbs" }, parts);
}

function countCells(c) {
  return [h("td", {}, c.confirmed), h("td", {}, c.awaitingReview), h("td", {}, c.missingCorePredicates)];
}

function countHeads() {
  return [h("th", {}, "Confirmed"), h("th", {}, "Awaiting review"), h("th", {}, "Missing")];
}

function knowledgeSummary(knowledge) {
  switch (knowledge.status) {
    case "selected":
      return h("pre", {}, valueText(knowledge.fact.revision.value));
    case "conflict":
      return h("div", {}, knowledge.eligible.map((f) => h("pre", {}, "• " + valueText(f.revision.value))));
    case "awaiting-judgement":
      return h("span", { class: "muted" }, knowledge.candidates.length + " candidate(s)");
    default:
      return h("span", { class: "muted" }, "—");
  }
}

function elementCard(entry) {
  const answer = entry.predicates;
  return h(
    "div",
    { class: "card" },
    h(
      "div",
      { class: "item-head" },
      h("b", {}, shortUrn(entry.element.element)),
      h("span", { class: "muted" }, entry.element.kind),
    ),
    entry.physicalCatalogReference && h("div", { class: "urn" }, entry.physicalCatalogReference),
    h(
      "table",
      {},
      h("tr", {}, h("th", {}, "Predicate"), h("th", {}, "Status"), h("th", {}, "Value")),
      answer.addresses.map((address) =>
        h(
          "tr",
          {},
          h("td", {}, address.predicate, address.language ? " (" + address.language + ")" : ""),
          h("td", {}, status(address.knowledge.status)),
          h("td", {}, knowledgeSummary(address.knowledge)),
        ),
      ),
      answer.missing.map((missing) =>
        h("tr", {}, h("td", {}, missing.predicate), h("td", {}, status("missing-knowledge")), h("td", {}, "")),
      ),
    ),
    json(entry, "Details"),
  );
}

async function showCatalog(p) {
  render(h("h1", {}, "Catalog"), crumbs(p), h("p", { class: "muted" }, "Loading…"));
  try {
    const recursive = p.table ? "true" : undefined;
    const read = await api(
      "GET",
      "/api/semantic/read" + query({ source: p.source, namespace: p.namespace, table: p.table, recursive, unconfirmed: "true" }),
    );
    const level = read.level;
    // The read's level carries no type name, so tell the levels apart by what they hold.
    const kind = level.dataSources ? "root" : level.namespaces ? "data-source" : level.tables ? "namespace" : "table";
    const children = [h("h1", {}, "Catalog"), crumbs(p), counts(level.counts)];
    children.push(h("div", { class: "urn" }, "Catalog Snapshot " + read.catalogSnapshot));
    if (kind === "root") {
      const sources = await api("GET", "/api/sources");
      children.push(
        h("h2", {}, "Data sources"),
        h(
          "table",
          {},
          h("tr", {}, h("th", {}, "Source"), countHeads()),
          level.dataSources.map((source) =>
            h(
              "tr",
              { class: "link", onclick: () => (location.hash = link("catalog", { source: source.registration })) },
              h("td", {}, source.registration),
              countCells(source.counts),
            ),
          ),
        ),
        json(sources, "Registered data sources (Physical Catalog)"),
      );
      if (level.domainWide.length) {
        children.push(h("h2", {}, "Domain-wide knowledge"), level.domainWide.map(elementCard));
      }
    } else if (kind === "data-source") {
      children.push(
        h("h2", {}, "Namespaces"),
        h(
          "table",
          {},
          h("tr", {}, h("th", {}, "Namespace"), countHeads()),
          level.namespaces.map((namespace) =>
            h(
              "tr",
              {
                class: "link",
                onclick: () => (location.hash = link("catalog", { source: p.source, namespace: namespace.namespace })),
              },
              h("td", {}, namespace.namespace),
              countCells(namespace.counts),
            ),
          ),
        ),
      );
    } else if (kind === "namespace") {
      children.push(
        h("h2", {}, "Tables"),
        h(
          "table",
          {},
          h("tr", {}, h("th", {}, "Table"), countHeads()),
          level.tables.map((table) =>
            h(
              "tr",
              {
                class: "link",
                onclick: () =>
                  (location.hash = link("catalog", { source: p.source, namespace: p.namespace, table: table.table })),
              },
              h("td", {}, table.table),
              countCells(table.counts),
            ),
          ),
        ),
      );
    } else if (kind === "table" && level.unit) {
      const unit = level.unit;
      children.push(h("h2", {}, "Dataset"), elementCard(unit.dataset));
      if (unit.fields.length) children.push(h("h2", {}, "Fields"), unit.fields.map(elementCard));
      if (unit.measures.length) children.push(h("h2", {}, "Measures"), unit.measures.map(elementCard));
      if (unit.correspondences.length)
        children.push(h("h2", {}, "Correspondences"), unit.correspondences.map(elementCard));
    }
    render(...children);
  } catch (error) {
    render(h("h1", {}, "Catalog"), crumbs(p), errorBox(error));
  }
}

// ---- review ----------------------------------------------------------------------------------

const PRESENTATION_KIND = { candidate: "confirmation", retirement: "retirement", conflict: "conflict" };

function reviewMaterial(item) {
  const evaluation = item.evaluation;
  if (!evaluation) return null;
  const record = evaluation.record;
  const material = record.evaluator && record.evaluator.reviewMaterial;
  const list = (values) => h("ul", {}, (values || []).map((value) => h("li", {}, value)));
  return h(
    "dl",
    { class: "material" },
    record.reason && [h("dt", {}, "Why it was not adopted"), h("dd", {}, record.reason)],
    material && [
      h("dt", {}, "Question"),
      h("dd", {}, material.question),
      h("dt", {}, "Uncertain"),
      h("dd", {}, material.uncertain),
      h("dt", {}, "Evidence for"),
      h("dd", {}, list(material.evidenceFor)),
      h("dt", {}, "Evidence against"),
      h("dd", {}, list(material.evidenceAgainst)),
      h("dt", {}, "Suggested answer"),
      h("dd", {}, h("b", {}, material.suggestedAnswer), list(material.suggestionReasons)),
    ],
  );
}

function presentedSummary(item) {
  const target = item.target;
  const value = item.fact ? valueText(item.fact.revision.value) : "";
  return `${target.predicate} of ${shortUrn(target.element)}: ${value}`.slice(0, 500);
}

async function presentation(item, facts, given) {
  if (given) return Number(given);
  const presented = await api("POST", "/api/semantic/present", {
    kind: PRESENTATION_KIND[item.item],
    fact: facts,
    context: "Shown on the Web UI review screen: " + presentedSummary(item),
  });
  return presented.presentation;
}

function answerForm(item, given, done) {
  const fact = item.fact.revision.fact;
  const wording = h("input", { placeholder: "Your words (required for a correction)" });
  const result = h("div");
  const submit = async (type) => {
    result.replaceChildren();
    const words = wording.value.trim();
    if (type === "correction" && !words) {
      result.append(errorBox({ message: "A correction states what is right." }));
      return;
    }
    try {
      const number = await presentation(item, [fact], given);
      const answer = { fact, type, wording: words || defaultWording(type), presentation: number };
      if (type === "correction") answer.contextSummary = presentedSummary(item);
      if (item.item === "retirement") answer.transition = "retire";
      const outcome = await api("POST", "/api/semantic/answer", { answers: [answer] });
      result.append(h("div", { class: "notice" }, "Recorded: " + JSON.stringify(outcome.outcomes)));
      done();
    } catch (error) {
      result.append(errorBox(error));
    }
  };
  return h(
    "div",
    { class: "item-actions stack" },
    wording,
    h(
      "div",
      { class: "row" },
      h("button", { type: "button", onclick: () => submit("consent") }, item.item === "retirement" ? "Retire" : "Consent"),
      h("button", { type: "button", class: "danger", onclick: () => submit("rejection") }, "Reject"),
      h("button", { type: "button", class: "ghost", onclick: () => submit("correction") }, "Correct"),
      h("button", { type: "button", class: "ghost", onclick: () => submit("unknown") }, "Don't know"),
    ),
    result,
  );
}

function defaultWording(type) {
  return {
    consent: "Consented on the Web UI review screen.",
    rejection: "Rejected on the Web UI review screen.",
    unknown: "Unknown to the deciding party.",
  }[type];
}

function conflictForm(item, given, done) {
  const name = "conflict-" + item.target.factAddress;
  const choices = item.eligible.map((fact, index) =>
    h(
      "label",
      { class: "row" },
      h("input", { type: "radio", name, value: fact.revision.fact, checked: index === 0, style: "width:auto" }),
      h("pre", {}, valueText(fact.revision.value)),
    ),
  );
  const wording = h("input", { placeholder: "Your words" });
  const result = h("div");
  const submit = async () => {
    result.replaceChildren();
    const chosen = main.querySelector(`input[name="${CSS.escape(name)}"]:checked`).value;
    const facts = item.eligible.map((fact) => fact.revision.fact);
    try {
      const number = await presentation(item, facts, given);
      await api("POST", "/api/semantic/select", {
        "fact-address": item.target.factAddress,
        fact: chosen,
        "passed-over": facts.filter((fact) => fact !== chosen),
        wording: wording.value.trim() || "Chosen on the Web UI review screen.",
        presentation: number,
      });
      result.append(h("div", { class: "notice" }, "Recorded."));
      done();
    } catch (error) {
      result.append(errorBox(error));
    }
  };
  return h(
    "div",
    { class: "item-actions stack" },
    choices,
    wording,
    h("button", { type: "button", onclick: submit }, "Choose"),
    result,
  );
}

function reviewItem(item, p, refresh) {
  const target = item.target;
  const facts = item.item === "conflict" ? item.eligible.map((f) => f.revision.fact) : [item.fact.revision.fact];
  // URNs hold commas but never spaces.
  const presented = (p.facts || "").split(/\s+/).filter(Boolean);
  const highlighted = facts.some((fact) => presented.includes(fact));
  return h(
    "div",
    { class: "card" + (highlighted ? " highlight" : "") },
    h(
      "div",
      { class: "item-head" },
      h("b", {}, target.predicate, " — ", shortUrn(target.element)),
      status(item.item),
    ),
    target.scopeDescription && h("div", { class: "muted" }, "Scope: " + target.scopeDescription),
    item.fact && h("div", {}, h("div", { class: "muted" }, "Proposed"), h("pre", {}, valueText(item.fact.revision.value))),
    reviewMaterial(item),
    item.premiseItems && item.premiseItems.length
      ? h("div", { class: "muted" }, "Rests on " + item.premiseItems.length + " other item(s); rejecting a premise rejects this.")
      : null,
    item.item === "conflict" ? conflictForm(item, p.presentation, refresh) : answerForm(item, p.presentation, refresh),
    json(item, "Details"),
  );
}

async function showReview(p) {
  render(h("h1", {}, "Review"), h("p", { class: "muted" }, "Loading…"));
  try {
    const review = await api("GET", "/api/semantic/review");
    const groups = review.groups || [];
    const refresh = () => setTimeout(() => showReview(p), 600);
    const children = [h("h1", {}, "Review")];
    if (p.presentation) {
      children.push(
        h(
          "div",
          { class: "notice" },
          `Answering presentation ${p.presentation}, which the agent registered. Highlighted items are the ones it presented. `,
          h("a", { href: link("review") }, "Answer without it"),
        ),
      );
    }
    children.push(
      h(
        "p",
        { class: "muted" },
        "You answer as yourself, the person running serve. The agent never answers for you.",
      ),
    );
    if (!groups.length) children.push(h("div", { class: "card" }, "Nothing awaits review."));
    for (const group of groups) {
      children.push(h("h2", {}, group.table ? shortUrn(group.table) : "Domain-wide"));
      children.push(group.items.map((item) => reviewItem(item, p, refresh)));
    }
    render(...children);
  } catch (error) {
    render(h("h1", {}, "Review"), errorBox(error));
  }
}

// ---- build -----------------------------------------------------------------------------------

let buildTimer = null;

async function showBuild() {
  const lines = h("div");
  const tasks = h("div");
  const controls = h("div", { class: "row" });
  const message = h("div");
  render(
    h("h1", {}, "Build"),
    h(
      "p",
      { class: "muted" },
      "The watching build runs the workspace's build tasks as they are created, inside this serve process.",
    ),
    controls,
    message,
    h("h2", {}, "Latest build output"),
    lines,
    h("h2", {}, "Build tasks"),
    tasks,
  );
  const act = async (path) => {
    message.replaceChildren();
    try {
      await api("POST", path, {});
    } catch (error) {
      message.append(errorBox(error));
    }
    refresh();
  };
  // Redraw a part only when what it shows changed, so open details stay open.
  const shown = new Map();
  const update = (node, key, value, draw) => {
    const text = JSON.stringify(value);
    if (shown.get(key) === text) return;
    shown.set(key, text);
    node.replaceChildren(...[draw()].flat());
  };
  const refresh = async () => {
    try {
      const build = await api("GET", "/api/build");
      update(controls, "controls", build.running, () => [
        build.running
          ? h("button", { type: "button", class: "danger", onclick: () => act("/api/build/stop") }, "Stop after the current task")
          : h("button", { type: "button", onclick: () => act("/api/build/start") }, "Start watching build"),
        h("span", { class: "muted" }, build.running ? "Running" : "Not running"),
      ]);
      update(lines, "lines", build.sequence, () =>
        build.lines.length
          ? build.lines.slice(-30).reverse().map((line) => buildLine(line.output))
          : h("div", { class: "muted" }, "No output yet."),
      );
      const list = await api("GET", "/api/semantic/tasks");
      update(tasks, "tasks", list.tasks, () => taskTable(list.tasks || []));
    } catch (error) {
      tasks.replaceChildren(errorBox(error));
    }
  };
  await refresh();
  buildTimer = setInterval(refresh, 3000);
}

function buildLine(output) {
  if (output.schema === "scalardb-analytics/build-task-event") {
    const task = output.task;
    return h(
      "div",
      { class: "card row" },
      status(task.status.state),
      h("span", {}, "#" + task.number, " ", workLabel(task.work)),
      h("span", { class: "muted" }, "awaiting review: " + output.awaitingReview),
    );
  }
  if (output.schema === "scalardb-analytics/error") return errorBox(output);
  return h("div", { class: "card" }, json(output, output.schema || "output"));
}

function workLabel(work) {
  if (!work) return "";
  return work.kind + (work.generator ? ": " + work.generator : "");
}

function taskTable(list) {
  if (!list.length) return h("div", { class: "muted" }, "No build tasks.");
  return h(
    "table",
    {},
    h("tr", {}, h("th", {}, "Task"), h("th", {}, "Kind"), h("th", {}, "State"), h("th", {}, "")),
    list
      .slice()
      .reverse()
      .slice(0, 200)
      .map((task) =>
        h(
          "tr",
          {},
          h("td", {}, "#" + task.number),
          h("td", {}, workLabel(task.work)),
          h("td", {}, status(task.status.state)),
          h(
            "td",
            {},
            task.status.state === "failed"
              ? h(
                  "button",
                  {
                    type: "button",
                    class: "ghost",
                    onclick: async () => {
                      await api("POST", "/api/semantic/resume/" + task.number, {});
                    },
                  },
                  "Resume",
                )
              : null,
            json(task, "Details"),
          ),
        ),
      ),
  );
}

// ---- query -----------------------------------------------------------------------------------

function showQuery() {
  const sql = h("textarea", { rows: 6, placeholder: "SELECT * FROM source.namespace.table LIMIT 10" });
  const result = h("div");
  const run = async () => {
    result.replaceChildren(h("p", { class: "muted" }, "Running…"));
    try {
      const output = await api("POST", "/api/query", { sql: sql.value });
      result.replaceChildren(
        h(
          "table",
          {},
          h("tr", {}, output.fields.map((field) => h("th", {}, field.name))),
          output.rows.map((row) => h("tr", {}, row.map((value) => h("td", {}, valueText(value))))),
        ),
        output.truncated ? h("div", { class: "notice" }, "The result was truncated.") : null,
      );
    } catch (error) {
      result.replaceChildren(errorBox(error));
    }
  };
  render(
    h("h1", {}, "Query"),
    h("div", { class: "stack" }, sql, h("button", { type: "button", onclick: run }, "Run"), result),
  );
}

// ---- navigation ------------------------------------------------------------------------------

function navigate() {
  clearInterval(buildTimer);
  const { view, parameters } = route();
  for (const anchor of document.querySelectorAll("#nav a")) {
    anchor.classList.toggle("active", anchor.dataset.view === view);
  }
  switch (view) {
    case "review":
      return showReview(parameters);
    case "build":
      return showBuild();
    case "query":
      return showQuery();
    default:
      return showCatalog(parameters);
  }
}

async function refreshHeader() {
  try {
    const read = await api("GET", "/api/semantic/read");
    document.getElementById("review-count").textContent = read.level.counts.awaitingReview || "";
  } catch {
    // The catalog view shows the error.
  }
  try {
    const build = await api("GET", "/api/build");
    const indicator = document.getElementById("build-indicator");
    indicator.textContent = build.running ? "● Build watching" : "Build stopped";
    indicator.classList.toggle("running", build.running);
  } catch {
    // Shown on the build view.
  }
}

// ---- agent chat ------------------------------------------------------------------------------

const chat = {
  log: document.getElementById("chat-log"),
  form: document.getElementById("chat-form"),
  input: document.getElementById("chat-input"),
  send: document.getElementById("chat-send"),
  cancel: document.getElementById("chat-cancel"),
  session: sessionStorage.getItem("agent-session"),
  after: 0,
  operations: new Map(),
  lastPresent: null,
  polling: false,
};

function chatAppend(node) {
  const atBottom = chat.log.scrollHeight - chat.log.scrollTop - chat.log.clientHeight < 40;
  chat.log.append(node);
  if (atBottom) chat.log.scrollTop = chat.log.scrollHeight;
}

function chatEvent(event) {
  switch (event.type) {
    case "user-message":
      chatAppend(h("div", { class: "msg user" }, event.text));
      break;
    case "text":
      chatAppend(h("div", { class: "msg agent" }, markdown(event.text)));
      break;
    case "operation": {
      const output = h("pre", {}, "…");
      const node = h("details", { class: "op" }, h("summary", { title: event.command }, "$ " + event.command), output);
      chat.operations.set(event.id, { node, output });
      if (/semantic\s+present/.test(event.command)) chat.lastPresent = event.command;
      chatAppend(node);
      break;
    }
    case "operation-result": {
      const operation = chat.operations.get(event.id);
      if (operation) {
        operation.output.textContent = event.output;
        operation.node.classList.toggle("failed", event.failed);
      }
      break;
    }
    case "presentation": {
      const facts = [...(chat.lastPresent || "").matchAll(/--fact[ =](\S+)/g)].map((m) => m[1].replace(/^['"]|['"]$/g, ""));
      chatAppend(
        h(
          "div",
          { class: "notice" },
          `The agent presented items for your judgement (presentation ${event.presentation}). `,
          h("a", { href: link("review", { presentation: event.presentation, facts: facts.join(" ") }) }, "Answer on the review screen"),
          " or reply here.",
        ),
      );
      break;
    }
    case "turn-end":
      chatAppend(
        h(
          "div",
          { class: "msg turn-end " + event.outcome },
          event.outcome === "completed" ? "" : event.outcome + (event.message ? ": " + event.message : ""),
        ),
      );
      refreshHeader();
      break;
  }
}

function chatRunning(running) {
  chat.send.disabled = running;
  chat.cancel.hidden = !running;
}

async function poll() {
  if (chat.polling || !chat.session) return;
  chat.polling = true;
  try {
    while (chat.session) {
      const session = chat.session;
      let events;
      try {
        events = await api("GET", `/api/agent/sessions/${session}/events` + query({ after: chat.after, wait: 25000 }));
      } catch (error) {
        if (error.code === "NOT_FOUND") {
          resetChat();
          return;
        }
        await new Promise((resolve) => setTimeout(resolve, 2000));
        continue;
      }
      if (session !== chat.session) return;
      for (const event of events.events) {
        chat.after = event.sequence;
        chatEvent(event);
      }
      chatRunning(events.running);
    }
  } finally {
    chat.polling = false;
  }
}

function resetChat() {
  chat.session = null;
  chat.after = 0;
  chat.operations.clear();
  sessionStorage.removeItem("agent-session");
  chat.log.replaceChildren();
  chatRunning(false);
}

async function sendMessage(event) {
  event.preventDefault();
  const text = chat.input.value.trim();
  if (!text) return;
  try {
    if (!chat.session) {
      const created = await api("POST", "/api/agent/sessions", {});
      chat.session = created.session;
      sessionStorage.setItem("agent-session", chat.session);
    }
    await api("POST", `/api/agent/sessions/${chat.session}/messages`, { text });
    chat.input.value = "";
    chatRunning(true);
    poll();
  } catch (error) {
    chatAppend(errorBox(error));
  }
}

async function setUpChat(workspace) {
  if (!workspace.agent) {
    document.getElementById("chat").classList.add("disabled");
    chatAppend(h("div", { class: "muted" }, "No agent is configured. Start serve with --agent to talk with one."));
    return;
  }
  document.getElementById("agent-name").textContent = Object.values(workspace.agent).join(" · ");
  chat.form.addEventListener("submit", sendMessage);
  chat.input.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) sendMessage(event);
  });
  chat.cancel.addEventListener("click", () => api("POST", `/api/agent/sessions/${chat.session}/cancel`, {}));
  document.getElementById("chat-new").addEventListener("click", resetChat);
  if (chat.session) poll();
}

// ---- start -----------------------------------------------------------------------------------

async function start() {
  const workspace = await api("GET", "/api/workspace");
  document.getElementById("workspace").textContent = workspace.workspace;
  await setUpChat(workspace);
  window.addEventListener("hashchange", navigate);
  navigate();
  refreshHeader();
  setInterval(refreshHeader, 5000);
}

start().catch((error) => render(errorBox(error)));
