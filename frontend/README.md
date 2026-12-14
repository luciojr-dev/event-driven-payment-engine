# Motor de Pagamentos — Frontend da demonstração

*Processamento assíncrono orientado a eventos.* Página estática e minimalista do Motor de Pagamentos (o repositório mantém o nome técnico original, `event-driven-payment-engine`, para preservar os links): `index.html`, `styles.css` e `app.js`, sem dependências, sem CDN e sem chaves de API.

> **Pagamentos que não cobram duas vezes — mesmo quando tudo falha.**
> Demonstração com dados sintéticos, sem backend conectado e sem movimentação de dinheiro real. Nenhuma chamada de rede é feita; o estado vive apenas na memória da página e recarregar restaura o início.

## Como abrir

Abra `index.html` no navegador ou sirva a pasta com qualquer servidor estático. Para publicação futura (ex.: Vercel), basta publicar esta pasta como site estático — não há etapa de build.

## O que a página mostra

- **Abertura com contexto:** o problema em uma frase e o aviso honesto de demonstração.
- **Como funciona em 3 passos:** receber uma vez só, processar por eventos, falhar sem perder nada.
- **Demonstração guiada:** um cenário por vez — aprovação, antifraude (acima de R$ 5.000,00), saldo insuficiente, cobrança duplicada (idempotência), falha com retries → DLQ e rajada de pagamentos — com decisão explicada e linha do tempo.
- **Detalhes técnicos sob demanda:** antifraude e idempotência, DLQ com reprocessamento auditado e reconciliação, eventos da sessão, arquitetura do backend e formulário para criar um pagamento manualmente.
