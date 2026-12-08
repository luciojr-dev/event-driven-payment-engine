"use strict";
/* Demonstração interativa local: nenhum backend é chamado.
   Todos os dados são sintéticos e vivem apenas na memória da página. */

const BRL = new Intl.NumberFormat("pt-BR", { style: "currency", currency: "BRL" });
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const statusLabel = {
  APPROVED: "APPROVED",
  REJECTED_ANTIFRAUD: "REJECTED_ANTIFRAUD",
  REJECTED_INSUFFICIENT_FUNDS: "REJECTED_INSUFFICIENT_FUNDS",
  FAILED_SENT_TO_DLQ: "FAILED_SENT_TO_DLQ",
  PROCESSING: "PROCESSING",
};
const reasonByStatus = {
  APPROVED: "Transação autorizada (simulação).",
  REJECTED_ANTIFRAUD: "Valor acima do limite antifraude de R$ 5.000,00.",
  REJECTED_INSUFFICIENT_FUNDS: "Saldo ou limite insuficiente (simulação).",
  FAILED_SENT_TO_DLQ: "Timeout do gateway após 3 tentativas; evento enviado à DLQ.",
  PROCESSING: "Aceito e aguardando processamento assíncrono (simulação).",
};

let seq = 100;
let offset = 1042;
const state = {
  payments: [],
  events: [],
  dlq: [],
  audit: [
    { time: "09:12 (simulado)", paymentId: "pay_demo_3c55aa", actor: "operador.demo", reason: "Gateway normalizado após timeout", result: "APPROVED (simulação local)" },
  ],
  selectedId: "pay_demo_c604bd",
};

function addEvent(topic, type, paymentId, detail) {
  state.events.push({ offset: offset++, topic, type, paymentId, detail });
}

function seedPayment(p) {
  const payment = Object.assign({ currency: "BRL", duplicates: 0, retries: 0, maskedCard: "**** **** **** 3456" }, p);
  payment.reason = payment.reason || reasonByStatus[payment.status];
  state.payments.push(payment);
  addEvent("payments.v1", "PaymentReceived", payment.id, "Aceite assíncrono simulado (equivalente ao HTTP 202).");
  if (payment.status === "FAILED_SENT_TO_DLQ") {
    addEvent("payments.v1", "PaymentRetryScheduled", payment.id, "Timeout do gateway; retries com backoff (3 tentativas).");
    addEvent("payments.dlq", "PaymentSentToDlq", payment.id, "Payload retido para auditoria e reprocessamento.");
    state.dlq.push({ paymentId: payment.id, amount: payment.amount, attempts: 3, state: "PENDENTE" });
  } else if (payment.status !== "PROCESSING") {
    addEvent("payments.v1", "PaymentProcessed", payment.id, "Status final: " + payment.status + ".");
  }
  return payment;
}

/* Massa inicial determinística (sintética). */
seedPayment({ id: "pay_demo_7f3a91", customer: "cust_demo_001", amount: 189.90, method: "CREDIT_CARD", status: "APPROVED", key: "pay_req_demo_0001", duplicates: 1 });
seedPayment({ id: "pay_demo_2b8c04", customer: "cust_demo_002", amount: 49.90, method: "PIX", status: "APPROVED", key: "pay_req_demo_0002", maskedCard: "—" });
seedPayment({ id: "pay_demo_9d1e77", customer: "cust_demo_003", amount: 7450.00, method: "CREDIT_CARD", status: "REJECTED_ANTIFRAUD", key: "pay_req_demo_0003" });
seedPayment({ id: "pay_demo_51aa20", customer: "cust_demo_004", amount: 320.00, method: "CREDIT_CARD", status: "REJECTED_INSUFFICIENT_FUNDS", key: "pay_req_demo_0004" });
seedPayment({ id: "pay_demo_83f0e2", customer: "cust_demo_005", amount: 1299.00, method: "CREDIT_CARD", status: "APPROVED", key: "pay_req_demo_0005" });
seedPayment({ id: "pay_demo_3c55aa", customer: "cust_demo_006", amount: 219.90, method: "PIX", status: "APPROVED", key: "pay_req_demo_0006", retries: 3, maskedCard: "—", reason: "Aprovado após reprocessamento simulado da DLQ." });
seedPayment({ id: "pay_demo_6a77d5", customer: "cust_demo_007", amount: 259.90, method: "BOLETO", status: "APPROVED", key: "pay_req_demo_0007", maskedCard: "—" });
seedPayment({ id: "pay_demo_1499f0", customer: "cust_demo_008", amount: 149.90, method: "CREDIT_CARD", status: "APPROVED", key: "pay_req_demo_0008", duplicates: 2 });
seedPayment({ id: "pay_demo_e19b38", customer: "cust_demo_009", amount: 549.90, method: "CREDIT_CARD", status: "FAILED_SENT_TO_DLQ", key: "pay_req_demo_0009", retries: 3 });
seedPayment({ id: "pay_demo_c604bd", customer: "cust_demo_010", amount: 999.99, method: "CREDIT_CARD", status: "FAILED_SENT_TO_DLQ", key: "pay_req_demo_0010", retries: 3 });
seedPayment({ id: "pay_demo_0f42c6", customer: "cust_demo_011", amount: 89.90, method: "PIX", status: "PROCESSING", key: "pay_req_demo_0011", maskedCard: "—" });

function createPayment({ customer, amount, method, condition, key }) {
  const existing = state.payments.find((p) => p.key === key);
  if (existing) {
    existing.duplicates += 1;
    addEvent("—", "DuplicateContained", existing.id, "Mesma Idempotency-Key (" + key + "): original retornado, sem republicar evento.");
    return { payment: existing, duplicate: true };
  }
  seq += 1;
  let status = "APPROVED", retries = 0;
  if (amount > 5000) status = "REJECTED_ANTIFRAUD";
  else if (condition === "insufficient") status = "REJECTED_INSUFFICIENT_FUNDS";
  else if (condition === "timeout") { status = "FAILED_SENT_TO_DLQ"; retries = 3; }
  const payment = seedPayment({
    id: "pay_demo_sim_" + String(seq).padStart(4, "0"),
    customer, amount, method, status, key, retries,
    maskedCard: method === "CREDIT_CARD" ? "**** **** **** 3456" : "—",
  });
  return { payment, duplicate: false };
}

const $ = (sel) => document.querySelector(sel);
const badge = (status) => '<span class="status ' + status + '">' + statusLabel[status] + "</span>";
const payLink = (id) => '<button type="button" class="row-link mono" data-open-payment="' + esc(id) + '">' + esc(id) + "</button>";

function notice(text, isError) {
  const el = $("#notice");
  el.textContent = text;
  el.className = "notice" + (isError ? " error" : "");
  el.hidden = false;
}

function render() {
  const ps = state.payments;
  const approved = ps.filter((p) => p.status === "APPROVED");
  const dlqPending = state.dlq.filter((d) => d.state === "PENDENTE");
  const duplicates = ps.reduce((n, p) => n + p.duplicates, 0);
  const volume = approved.reduce((n, p) => n + p.amount, 0);

  $("#kpis").innerHTML = [
    ["Pagamentos simulados", ps.length, "base sintética local"],
    ["Aprovados", approved.length + " (" + Math.round((approved.length / ps.length) * 100) + "%)", "sobre a base local"],
    ["Volume aprovado", BRL.format(volume), "soma sintética, sem liquidação"],
    ["DLQ pendente", dlqPending.length, duplicates + " duplicidade(s) contida(s)"],
  ].map(([l, v, n]) => '<div class="kpi"><p class="kpi-label">' + l + '</p><p class="kpi-value">' + v + '</p><p class="kpi-note">' + n + "</p></div>").join("");

  $("#recent-body").innerHTML = ps.slice(-7).reverse().map((p) =>
    "<tr><td>" + payLink(p.id) + "</td><td class='mono'>" + esc(p.customer) + "</td><td class='num'>" + BRL.format(p.amount) + "</td><td>" + badge(p.status) + "</td><td>" + p.retries + "</td></tr>"
  ).join("");

  const counts = {};
  ps.forEach((p) => { counts[p.status] = (counts[p.status] || 0) + 1; });
  $("#status-bars").innerHTML = Object.keys(statusLabel).filter((s) => counts[s]).map((s) => {
    const pct = Math.round((counts[s] / ps.length) * 100);
    const cls = s === "FAILED_SENT_TO_DLQ" ? "bad" : s.startsWith("REJECTED") ? "warn" : "";
    return '<div class="bar-row"><span class="mono">' + s + '</span><div class="bar-track"><div class="bar-fill ' + cls + '" style="width:' + pct + '%"></div></div><span class="num">' + counts[s] + "</span></div>";
  }).join("");

  /* Detalhe */
  const sel = ps.find((p) => p.id === state.selectedId) || ps[0];
  state.selectedId = sel.id;
  $("#detail-title").textContent = "Pagamento " + sel.id;
  $("#detail-grid").innerHTML = [
    ["Status", badge(sel.status)], ["Valor", BRL.format(sel.amount) + " " + sel.currency],
    ["Cliente", '<span class="mono">' + esc(sel.customer) + "</span>"], ["Método", sel.method],
    ["Cartão", sel.maskedCard], ["Retries", sel.retries],
    ["Idempotency-Key", '<span class="mono">' + esc(sel.key) + "</span>"], ["Reenvios contidos", sel.duplicates],
    ["Motivo", esc(sel.reason)],
  ].map(([k, v]) => "<div><dt>" + k + "</dt><dd>" + v + "</dd></div>").join("");
  $("#timeline").innerHTML = timelineFor(sel).map((t) =>
    '<li class="' + (t.cls || "") + '"><span class="t-title">' + t.title + '</span> <span class="t-meta">' + t.meta + "</span><p>" + t.text + "</p></li>"
  ).join("");
  $("#detail-list-body").innerHTML = ps.slice().reverse().map((p) =>
    "<tr><td>" + payLink(p.id) + "</td><td class='mono'>" + esc(p.customer) + "</td><td class='num'>" + BRL.format(p.amount) + "</td><td>" + badge(p.status) + "</td><td class='mono'>" + esc(p.key) + "</td></tr>"
  ).join("");

  /* Antifraude + idempotência */
  const blocked = ps.filter((p) => p.status === "REJECTED_ANTIFRAUD");
  $("#antifraud-count").textContent = blocked.length + " bloqueio(s)";
  $("#antifraud-body").innerHTML = blocked.map((p) =>
    "<tr><td>" + payLink(p.id) + "</td><td class='num'>" + BRL.format(p.amount) + "</td><td>Acima de R$ 5.000,00</td></tr>"
  ).join("") || '<tr><td colspan="3">Nenhum bloqueio na simulação.</td></tr>';
  $("#idem-count").textContent = duplicates + " duplicidade(s) contida(s)";
  $("#idem-body").innerHTML = ps.filter((p) => p.duplicates > 0).map((p) =>
    "<tr><td class='mono'>" + esc(p.key) + "</td><td>" + payLink(p.id) + "</td><td>" + p.duplicates + "</td></tr>"
  ).join("") || '<tr><td colspan="3">Nenhum reenvio ainda. Rode o cenário de idempotência.</td></tr>';

  /* Eventos */
  $("#events-body").innerHTML = state.events.slice(-14).reverse().map((e) =>
    "<tr><td class='mono'>" + e.offset + "</td><td class='mono'>" + esc(e.topic) + "</td><td class='mono'>" + esc(e.type) + "</td><td>" + payLink(e.paymentId) + "</td><td>" + esc(e.detail) + "</td></tr>"
  ).join("");

  /* DLQ + auditoria + reconciliação */
  $("#dlq-count").textContent = dlqPending.length + " pendente(s)";
  $("#dlq-body").innerHTML = state.dlq.map((d) =>
    "<tr><td>" + payLink(d.paymentId) + "</td><td class='num'>" + BRL.format(d.amount) + "</td><td>" + d.attempts + "</td><td>" + (d.state === "PENDENTE" ? '<span class="tag warn">PENDENTE</span>' : '<span class="tag ok">REPROCESSADO</span>') + "</td></tr>"
  ).join("") || '<tr><td colspan="4">DLQ vazia na simulação.</td></tr>';
  $("#dlq-select").innerHTML = dlqPending.map((d) =>
    '<option value="' + esc(d.paymentId) + '">' + esc(d.paymentId) + " · " + BRL.format(d.amount) + "</option>"
  ).join("") || '<option value="">Nenhum registro pendente</option>';
  $("#audit-body").innerHTML = state.audit.slice().reverse().map((a) =>
    "<tr><td>" + esc(a.time) + "</td><td class='mono'>" + esc(a.paymentId) + "</td><td>" + esc(a.actor) + "</td><td>" + esc(a.reason) + "</td><td>" + esc(a.result) + "</td></tr>"
  ).join("");
  $("#recon-summary").innerHTML =
    "<p><strong>Base local:</strong> " + ps.length + " pagamento(s) sintético(s) · " +
    "<strong>aprovados:</strong> " + approved.length + " (" + BRL.format(volume) + ") · " +
    "<strong>recusados:</strong> " + ps.filter((p) => p.status.startsWith("REJECTED")).length + " · " +
    "<strong>DLQ pendente:</strong> " + dlqPending.length + " · " +
    "<strong>duplicidades contidas:</strong> " + duplicates + ".</p>" +
    '<p class="hint">Reconciliação ilustrativa sobre a base local; não há extrato nem liquidação real.</p>';
}

function timelineFor(p) {
  const steps = [
    { title: "Pagamento recebido", meta: "t+0 ms (ilustrativo)", text: "Payload validado; cartão mascarado como " + p.maskedCard + "." },
    { title: "Idempotência verificada", meta: "chave " + p.key, text: p.duplicates > 0 ? p.duplicates + " reenvio(s) com a mesma chave contido(s), sem duplicar cobrança." : "Chave nova registrada; nenhum reenvio até aqui." },
    { title: "Evento publicado", meta: "payments.v1", text: "Status PROCESSING persistido e aceite assíncrono (HTTP 202 no backend real)." },
    { title: "Consumer processou", meta: "regras de negócio", text: "Antifraude (limite de R$ 5.000,00) e saldo/limite avaliados." },
  ];
  if (p.status === "FAILED_SENT_TO_DLQ") {
    steps.push({ title: "Timeout do gateway", meta: "tentativas 1–3", text: "Retries com backoff exponencial esgotados.", cls: "warn" });
    steps.push({ title: "Enviado à DLQ", meta: "payments.dlq", text: "Payload retido para auditoria e reprocessamento manual.", cls: "bad" });
  } else if (p.status === "PROCESSING") {
    steps.push({ title: "Aguardando conclusão", meta: "PROCESSING", text: "Na simulação, este registro permanece em processamento.", cls: "warn" });
  } else {
    steps.push({
      title: "Status final: " + p.status, meta: "retries: " + p.retries, text: p.reason,
      cls: p.status === "APPROVED" ? "" : "warn",
    });
  }
  return steps;
}

/* Cenários */
function runScenario(name) {
  const base = { customer: "cust_demo_sim", method: "CREDIT_CARD", condition: "normal" };
  let msg = "";
  if (name === "approved") {
    const r = createPayment({ ...base, amount: 189.90, key: "pay_req_sim_" + (++seq) });
    state.selectedId = r.payment.id;
    msg = "Cenário de aprovação: " + r.payment.id + " → APPROVED (" + BRL.format(r.payment.amount) + ").";
  } else if (name === "antifraud") {
    const r = createPayment({ ...base, amount: 7450.00, key: "pay_req_sim_" + (++seq) });
    state.selectedId = r.payment.id;
    msg = "Antifraude: " + BRL.format(r.payment.amount) + " acima de R$ 5.000,00 → REJECTED_ANTIFRAUD (" + r.payment.id + ").";
  } else if (name === "insufficient") {
    const r = createPayment({ ...base, amount: 320.00, condition: "insufficient", key: "pay_req_sim_" + (++seq) });
    state.selectedId = r.payment.id;
    msg = "Saldo insuficiente: " + r.payment.id + " → REJECTED_INSUFFICIENT_FUNDS.";
  } else if (name === "timeout") {
    const r = createPayment({ ...base, amount: 999.99, condition: "timeout", key: "pay_req_sim_" + (++seq) });
    state.selectedId = r.payment.id;
    msg = "Timeout: 3 retries com backoff esgotados; " + r.payment.id + " → FAILED_SENT_TO_DLQ. Veja em DLQ e reconciliação.";
  } else if (name === "idempotent") {
    const key = "pay_req_idem_" + (++seq);
    const first = createPayment({ ...base, amount: 149.90, key });
    const second = createPayment({ ...base, amount: 149.90, key });
    state.selectedId = first.payment.id;
    msg = "Idempotência: chave " + key + " enviada duas vezes; o reenvio retornou o original " + second.payment.id + " sem duplicar cobrança nem republicar evento.";
  } else if (name === "burst") {
    const amounts = [29.90, 59.90, 89.90, 119.90, 149.90, 199.90, 249.90, 320.00, 499.90, 899.90, 1299.00, 6200.00];
    amounts.forEach((amount, i) => createPayment({
      ...base, amount, customer: "cust_demo_burst_" + (i + 1),
      condition: i === 7 ? "insufficient" : "normal", key: "pay_req_burst_" + (++seq),
    }));
    msg = "Rajada: 12 pagamentos sintéticos criados (10 aprovados, 1 saldo insuficiente, 1 antifraude).";
  }
  render();
  notice(msg);
}

document.addEventListener("click", (ev) => {
  const scenarioBtn = ev.target.closest("[data-scenario]");
  if (scenarioBtn) { runScenario(scenarioBtn.dataset.scenario); return; }
  const openBtn = ev.target.closest("[data-open-payment]");
  if (openBtn) {
    state.selectedId = openBtn.dataset.openPayment;
    render();
    location.hash = "#detalhe";
  }
});

$("#pay-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  const fd = new FormData(ev.target);
  const r = createPayment({
    customer: String(fd.get("customer")).trim(),
    amount: Number(fd.get("amount")),
    method: String(fd.get("method")),
    condition: String(fd.get("condition")),
    key: String(fd.get("idem")).trim(),
  });
  state.selectedId = r.payment.id;
  render();
  $("#form-result").innerHTML = '<div class="result-box"><p><strong>' +
    (r.duplicate ? "Duplicidade contida (idempotência)" : "Pagamento criado na simulação") +
    '</strong></p><p class="mono">' + esc(r.payment.id) + "</p><p>" + badge(r.payment.status) +
    " · " + BRL.format(r.payment.amount) + "</p><p>" + esc(r.payment.reason) + "</p>" +
    (r.duplicate ? "<p>Mesma chave: o original foi retornado. Gere uma nova chave para outro pagamento.</p>" : "") +
    '<p><a href="#detalhe">Abrir detalhe e timeline →</a></p></div>';
  notice(r.duplicate ? "Reenvio contido pela idempotência: nenhum pagamento novo foi criado." : "Pagamento " + r.payment.id + " criado na simulação local.");
});
$("#new-key").addEventListener("click", () => { $("#idem-input").value = "pay_req_demo_" + (++seq); });

$("#dlq-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  const fd = new FormData(ev.target);
  const id = String(fd.get("dlqId") || "");
  const record = state.dlq.find((d) => d.paymentId === id && d.state === "PENDENTE");
  if (!record) { notice("Nenhum registro pendente selecionado na DLQ.", true); return; }
  const payment = state.payments.find((p) => p.id === id);
  record.state = "REPROCESSADO";
  payment.status = "APPROVED";
  payment.reason = "Aprovado após reprocessamento simulado da DLQ.";
  addEvent("payments.v1", "DlqReprocessed", id, "Reprocessamento simulado local por " + String(fd.get("actor")).trim() + ".");
  state.audit.push({
    time: new Date().toLocaleTimeString("pt-BR") + " (simulação local)",
    paymentId: id,
    actor: String(fd.get("actor")).trim(),
    reason: String(fd.get("reason")).trim(),
    result: "APPROVED (simulação local)",
  });
  render();
  notice("DLQ: " + id + " reprocessado na simulação local e auditado (ator, motivo e horário registrados). Nenhum backend foi chamado.");
});

function lookup(id) {
  const p = state.payments.find((x) => x.id === id);
  const box = $("#lookup-result");
  if (!p) {
    box.innerHTML = '<div class="result-box error"><p><strong>404 (simulado)</strong></p><p>Nenhum pagamento com o ID <span class="mono">' + esc(id) + "</span> na base sintética local.</p></div>";
    return;
  }
  box.innerHTML = '<div class="result-box"><p><strong>200 (simulado)</strong></p><p class="mono">' + esc(p.id) +
    "</p><p>" + badge(p.status) + " · " + BRL.format(p.amount) + " · retries: " + p.retries +
    "</p><p>" + esc(p.reason) + '</p><p><button type="button" class="row-link" data-open-payment="' + esc(p.id) + '">Abrir detalhe e timeline →</button></p></div>';
}
$("#lookup-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  lookup(String(new FormData(ev.target).get("paymentId")).trim());
});
$("#lookup-missing").addEventListener("click", () => {
  $("#lookup-input").value = "pay_demo_inexistente";
  lookup("pay_demo_inexistente");
});

/* Roteamento por hash */
const routes = {
  "visao-geral": "Visão geral",
  "novo-pagamento": "Novo pagamento",
  "detalhe": "Detalhe e timeline",
  "antifraude-idempotencia": "Antifraude e idempotência",
  "eventos": "Eventos",
  "dlq-reconciliacao": "DLQ e reconciliação",
  "arquitetura": "Arquitetura",
  "guia": "Guia de uso",
};
function applyRoute() {
  const route = routes[location.hash.replace("#", "")] ? location.hash.replace("#", "") : "visao-geral";
  Object.keys(routes).forEach((r) => { document.getElementById("view-" + r).hidden = r !== route; });
  document.querySelectorAll("#nav a").forEach((a) => {
    if (a.dataset.route === route) a.setAttribute("aria-current", "page");
    else a.removeAttribute("aria-current");
  });
  $("#page-title").textContent = routes[route];
  document.title = routes[route] + " — Payment Engine (demonstração)";
}
window.addEventListener("hashchange", applyRoute);
render();
applyRoute();
