# Frontend — Console operacional (demonstração)

Frontend estático do Event-Driven Payment Engine: `index.html`, `styles.css` e `app.js`, sem dependências, sem CDN e sem chaves de API.

> **Demonstração interativa com dados sintéticos e sem backend conectado.** Nenhuma chamada de rede é feita e não há telemetria ao vivo. O estado vive apenas na memória da página; recarregar restaura os dados iniciais.

## Como abrir

Abra `index.html` no navegador ou sirva a pasta com qualquer servidor estático. Para publicação futura (ex.: Vercel), basta publicar esta pasta como site estático — não há etapa de build.

## O que dá para testar

- **Visão geral:** KPIs e distribuição por status da base sintética local.
- **Novo pagamento:** formulário com as regras demonstradas e cenários em um clique — aprovação, antifraude (acima de R$ 5.000,00), saldo insuficiente, timeout com retries/DLQ, idempotência com a mesma chave e rajada de 12 pagamentos.
- **Detalhe e timeline:** sequência simulada do processamento de cada pagamento.
- **Antifraude e idempotência:** bloqueios e duplicidades contidas.
- **Eventos:** log sintético dos tópicos `payments.v1` e `payments.dlq`.
- **DLQ e reconciliação:** reprocessamento auditado na simulação local (ator, motivo e horário), resumo de reconciliação e consulta por `paymentId` com resultado e 404 simulado.
- **Arquitetura e guia de uso:** fluxo do backend de referência e limitações da demonstração.

## Rotas diretas (hash)

`#visao-geral` · `#novo-pagamento` · `#detalhe` · `#antifraude-idempotencia` · `#eventos` · `#dlq-reconciliacao` · `#arquitetura` · `#guia`
