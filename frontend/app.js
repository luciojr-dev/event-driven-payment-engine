"use strict";
/* Demonstração interativa local: nenhum backend é chamado.
   Todos os dados são sintéticos e vivem apenas na memória da página. */

const BRL = new Intl.NumberFormat("pt-BR", { style: "currency", currency: "BRL" });
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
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
  selectedId: "pay_demo_7f3a91",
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
function pill(status) {
  const cls = status === "APPROVED" ? "ok" : status === "FAILED_SENT_TO_DLQ" ? "bad" : "warn";
  return '<span class="pill ' + cls + '">' + status + "</span>";
}
const payLink = (id) => '<button type="button" class="row-link mono" data-open-payment="' + esc(id) + '">' + esc(id) + "</button>";

function notice(text, isError) {
  const el = $("#notice");
  el.textContent = text;
  el.className = "notice" + (isError ? " error" : "");
  el.hidden = false;
}

function timelineFor(p) {
  const steps = [
    { title: "Pedido recebido", meta: "t+0 ms (ilustrativo)", text: "Payload validado; cartão mascarado como " + p.maskedCard + "." },
    { title: "Idempotência verificada", meta: "chave " + p.key, text: p.duplicates > 0 ? p.duplicates + " reenvio(s) com a mesma chave contido(s), sem duplicar cobrança." : "Chave nova registrada; nenhum reenvio até aqui." },
    { title: "Evento publicado", meta: "payments.v1", text: "Pagamento e evento gravados juntos (outbox); aceite assíncrono, equivalente ao HTTP 202." },
    { title: "Regras aplicadas", meta: "antifraude · saldo", text: "Limite antifraude de R$ 5.000,00 e saldo/limite avaliados antes da cobrança." },
  ];
  if (p.status === "FAILED_SENT_TO_DLQ") {
    steps.push({ title: "Gateway não respondeu", meta: "tentativas 1–3", text: "Novas tentativas com espera crescente, sem bloquear os demais pagamentos.", cls: "warn" });
    steps.push({ title: "Guardado para investigação", meta: "payments.dlq", text: "Nada foi perdido: o pagamento espera na DLQ e pode ser reprocessado com auditoria.", cls: "bad" });
  } else if (p.status === "PROCESSING") {
    steps.push({ title: "Aguardando conclusão", meta: "PROCESSING", text: "Na simulação, este registro permanece em processamento.", cls: "warn" });
  } else {
    steps.push({
      title: "Decisão final: " + p.status, meta: "retries: " + p.retries, text: p.reason,
      cls: p.status === "APPROVED" ? "" : "warn",
    });
  }
  return steps;
}

const scenarioCopy = {
  approved: ["Pagamento aprovado", "O caminho feliz: pedido aceito, evento publicado, regras aprovadas e cobrança autorizada pelo gateway sintético."],
  antifraud: ["Bloqueado pelo antifraude", "Valor acima do limite de R$ 5.000,00: o motor recusa antes de tentar cobrar e registra o motivo. Regra simples e explicável — não é um modelo real de risco."],
  insufficient: ["Saldo insuficiente", "O gateway sintético recusou por saldo/limite. A recusa é definitiva para este pedido e fica registrada com o motivo."],
  idempotent: ["Cobrança duplicada evitada", "O mesmo pedido foi enviado duas vezes com a mesma chave de idempotência. O segundo envio devolveu o pagamento original: uma cobrança só, nenhum evento republicado."],
  timeout: ["Falha tratada sem perder o pagamento", "O gateway não respondeu. O motor tentou de novo três vezes com espera crescente e, ao esgotar, guardou o pagamento na DLQ para investigação e reprocessamento auditado."],
  burst: ["Rajada de pagamentos", "Doze pedidos de uma vez: dez aprovados, um saldo insuficiente e um bloqueio antifraude. Cada um com sua própria trilha — demonstração funcional, não teste de carga."],
};

function showResult(scenario, payment) {
  const [title, explain] = scenarioCopy[scenario] || ["Resultado", payment.reason];
  $("#result-title").textContent = title;
  $("#result-explain").textContent = explain;
  $("#result-decision").innerHTML = [
    ["Status", pill(payment.status)],
    ["Valor", BRL.format(payment.amount)],
    ["Pagamento", '<span class="mono">' + esc(payment.id) + "</span>"],
    ["Tentativas extras", payment.retries],
    ["Reenvios contidos", payment.duplicates],
  ].map(([k, v]) => "<div><dt>" + k + "</dt><dd>" + v + "</dd></div>").join("");
  $("#timeline").innerHTML = timelineFor(payment).map((t) =>
    '<li class="' + (t.cls || "") + '"><span class="t-title">' + t.title + '</span><span class="t-meta">' + esc(t.meta) + "</span><p>" + esc(t.text) + "</p></li>"
  ).join("");
}

function render() {
  const ps = state.payments;
  const approved = ps.filter((p) => p.status === "APPROVED");
  const dlqPending = state.dlq.filter((d) => d.state === "PENDENTE");
  const duplicates = ps.reduce((n, p) => n + p.duplicates, 0);
  const volume = approved.reduce((n, p) => n + p.amount, 0);

  $("#recent-body").innerHTML = ps.slice(-10).reverse().map((p) =>
    "<tr><td>" + payLink(p.id) + "</td><td class='mono'>" + esc(p.customer) + "</td><td class='num'>" + BRL.format(p.amount) + "</td><td>" + pill(p.status) + "</td><td>" + p.retries + "</td></tr>"
  ).join("");

  const blocked = ps.filter((p) => p.status === "REJECTED_ANTIFRAUD");
  $("#antifraud-count").textContent = blocked.length + " bloqueio(s)";
  $("#antifraud-body").innerHTML = blocked.map((p) =>
    "<tr><td>" + payLink(p.id) + "</td><td class='num'>" + BRL.format(p.amount) + "</td><td>Acima de R$ 5.000,00</td></tr>"
  ).join("") || '<tr><td colspan="3">Nenhum bloqueio na simulação.</td></tr>';
  $("#idem-count").textContent = duplicates + " duplicidade(s) contida(s)";
  $("#idem-body").innerHTML = ps.filter((p) => p.duplicates > 0).map((p) =>
    "<tr><td class='mono'>" + esc(p.key) + "</td><td>" + payLink(p.id) + "</td><td>" + p.duplicates + "</td></tr>"
  ).join("") || '<tr><td colspan="3">Nenhum reenvio ainda. Rode o cenário de cobrança duplicada.</td></tr>';

  $("#events-body").innerHTML = state.events.slice(-14).reverse().map((e) =>
    "<tr><td class='mono'>" + e.offset + "</td><td class='mono'>" + esc(e.topic) + "</td><td class='mono'>" + esc(e.type) + "</td><td>" + payLink(e.paymentId) + "</td><td>" + esc(e.detail) + "</td></tr>"
  ).join("");

  $("#dlq-count").textContent = dlqPending.length + " pendente(s)";
  $("#dlq-body").innerHTML = state.dlq.map((d) =>
    "<tr><td>" + payLink(d.paymentId) + "</td><td class='num'>" + BRL.format(d.amount) + "</td><td>" + d.attempts + "</td><td>" + (d.state === "PENDENTE" ? '<span class="pill warn">PENDENTE</span>' : '<span class="pill ok">REPROCESSADO</span>') + "</td></tr>"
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
    "<p>Resumo interno da sessão; não é conciliação bancária nem liquidação real.</p>";
}

/* Cenários guiados */
function runScenario(name) {
  const base = { customer: "cust_demo_sim", method: "CREDIT_CARD", condition: "normal" };
  let payment;
  if (name === "approved") {
    payment = createPayment({ ...base, amount: 189.90, key: "pay_req_sim_" + (++seq) }).payment;
  } else if (name === "antifraud") {
    payment = createPayment({ ...base, amount: 7450.00, key: "pay_req_sim_" + (++seq) }).payment;
  } else if (name === "insufficient") {
    payment = createPayment({ ...base, amount: 320.00, condition: "insufficient", key: "pay_req_sim_" + (++seq) }).payment;
  } else if (name === "timeout") {
    payment = createPayment({ ...base, amount: 999.99, condition: "timeout", key: "pay_req_sim_" + (++seq) }).payment;
  } else if (name === "idempotent") {
    const key = "pay_req_idem_" + (++seq);
    payment = createPayment({ ...base, amount: 149.90, key }).payment;
    createPayment({ ...base, amount: 149.90, key });
  } else if (name === "burst") {
    const amounts = [29.90, 59.90, 89.90, 119.90, 149.90, 199.90, 249.90, 320.00, 499.90, 899.90, 1299.00, 6200.00];
    amounts.forEach((amount, i) => {
      payment = createPayment({
        ...base, amount, customer: "cust_demo_burst_" + (i + 1),
        condition: i === 7 ? "insufficient" : "normal", key: "pay_req_burst_" + (++seq),
      }).payment;
    });
    payment = state.payments[state.payments.length - 3]; // um aprovado da rajada para a timeline
  }
  state.selectedId = payment.id;
  document.querySelectorAll(".scenario").forEach((b) =>
    b.setAttribute("aria-pressed", String(b.dataset.scenario === name)));
  render();
  showResult(name, payment);
}

document.addEventListener("click", (ev) => {
  const scenarioBtn = ev.target.closest("[data-scenario]");
  if (scenarioBtn) { runScenario(scenarioBtn.dataset.scenario); return; }
  const openBtn = ev.target.closest("[data-open-payment]");
  if (openBtn) {
    const p = state.payments.find((x) => x.id === openBtn.dataset.openPayment);
    if (p) {
      state.selectedId = p.id;
      showResult(null, p);
      document.getElementById("demonstracao").scrollIntoView({ behavior: "smooth" });
    }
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
  showResult(r.duplicate ? "idempotent" : null, r.payment);
  $("#form-result").innerHTML = '<div class="result-box"><p><strong>' +
    (r.duplicate ? "Duplicidade contida (idempotência)" : "Pagamento criado na simulação") +
    '</strong></p><p class="mono">' + esc(r.payment.id) + "</p><p>" + pill(r.payment.status) +
    " · " + BRL.format(r.payment.amount) + "</p><p>" + esc(r.payment.reason) + "</p>" +
    (r.duplicate ? "<p>Mesma chave: o original foi retornado. Gere uma nova chave para outro pagamento.</p>" : "") +
    "</div>";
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
  showResult(null, payment);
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
    "</p><p>" + pill(p.status) + " · " + BRL.format(p.amount) + " · retries: " + p.retries +
    "</p><p>" + esc(p.reason) + '</p><p><button type="button" class="row-link" data-open-payment="' + esc(p.id) + '">Ver na demonstração →</button></p></div>';
}
$("#lookup-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  lookup(String(new FormData(ev.target).get("paymentId")).trim());
});
$("#lookup-missing").addEventListener("click", () => {
  $("#lookup-input").value = "pay_demo_inexistente";
  lookup("pay_demo_inexistente");
});

/* Tema */
const themeBtn = $("#theme-btn");
function applyTheme(t) { document.documentElement.dataset.theme = t; }
applyTheme(window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");
themeBtn.addEventListener("click", () => {
  applyTheme(document.documentElement.dataset.theme === "dark" ? "light" : "dark");
});

/* Estado inicial: cenário de aprovação já visível */
render();
showResult("approved", state.payments.find((p) => p.id === state.selectedId));
