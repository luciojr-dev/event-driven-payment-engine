# Guia de uso — Motor de Pagamentos

*Processamento assíncrono orientado a eventos.* O repositório mantém o nome técnico original (`event-driven-payment-engine`) para preservar os links; **Motor de Pagamentos** é o nome de exibição.

Este guia explica como revisar a demonstração, executar os cenários e entender o que cada resultado significa.

> A página em `frontend/` é uma **demonstração interativa com dados sintéticos**. Ela não está conectada ao backend Java, não movimenta dinheiro e não mostra telemetria ao vivo. O backend local usa PostgreSQL e Kafka/Redpanda, mas o gateway de pagamento continua sintético.

## 1. Abertura e contexto

![Abertura da demonstração](images/01-visao-geral.png)

A página abre com o problema em uma frase — **pagamentos que não cobram duas vezes, mesmo quando tudo falha** — seguida de "como funciona" em 3 passos: receber uma vez só (idempotência), processar por eventos (outbox + Kafka) e falhar sem perder nada (retries e DLQ).

Os números exibidos pertencem apenas à sessão da demonstração. Recarregar a página restaura o conjunto inicial.

## 2. Criar um pagamento

Na seção expansível **Criar um pagamento manualmente**, dentro de Detalhes técnicos:

1. Informe um cliente sintético, por exemplo `cust_demo_001`.
2. Informe o valor em BRL.
3. Escolha o método de pagamento.
4. Mantenha ou altere a `Idempotency-Key` quando quiser testar duplicidade.
5. Envie e acompanhe o estado na tabela/detalhe.

Estados possíveis:

- `PROCESSING`: aceito e aguardando/em processamento assíncrono.
- `APPROVED`: aprovado pelo gateway sintético.
- `REJECTED_ANTIFRAUD`: barrado por uma regra explicável.
- `REJECTED_INSUFFICIENT_FUNDS`: recusado pelo cenário sintético de saldo/limite.
- `FAILED_SENT_TO_DLQ`: tentativas esgotadas; requer investigação operacional.

## 3. Detalhe e timeline

![Demonstração guiada e timeline](images/02-detalhe-pagamento.png)

Na demonstração guiada, cada cenário mostra um pagamento por vez. Para ver:

- identificador, cliente, valor, método e cartão mascarado;
- status e motivo da decisão;
- código de decisão, quando houver;
- tentativas e ciclo de processamento;
- linha do tempo dos eventos simulados.

A timeline ajuda a responder “o que aconteceu com este pagamento?” sem depender apenas do status final.

## 4. Cenários guiados

### Aprovação

Execute o cenário de aprovação. O pagamento deve terminar em `APPROVED`. Abra o detalhe e confira a sequência de aceite, publicação, antifraude e autorização sintética.

### Antifraude acima do limite

Execute o cenário antifraude. O valor acima de R$ 5.000 deve gerar `REJECTED_ANTIFRAUD`, com código e explicação da regra. Isso demonstra uma política determinística simples, não um modelo real de risco.

### Saldo insuficiente

Execute o cenário de saldo insuficiente. O resultado esperado é `REJECTED_INSUFFICIENT_FUNDS`. Nenhum banco ou emissor real é consultado.

### Timeout, retries e DLQ

Execute o cenário de timeout. A demonstração deve mostrar tentativas repetidas com backoff e, ao esgotar o limite, o envio para a DLQ. No backend, esses retries são agendados de forma durável na outbox; na demonstração estática, a sequência é simulada no navegador.

### Idempotência

![Antifraude e idempotência](images/03-antifraude-idempotencia.png)

Envie duas vezes com a mesma `Idempotency-Key` e os mesmos dados. O resultado correto é um único pagamento e o mesmo `paymentId` nas duas respostas.

No backend, reutilizar a mesma chave com dados diferentes é conflito: a API não deve fingir que é o mesmo pagamento.

### Rajada de pagamentos

Execute a rajada para criar vários pagamentos sintéticos. Use a tabela, os eventos e a reconciliação para observar distribuição de estados. Isso é uma demonstração funcional, não um teste de carga nem prova de desempenho.

## 5. Consulta por paymentId

Na reconciliação/consulta, informe um `paymentId` existente para abrir seu resumo. Informe um identificador inexistente para ver o comportamento equivalente a “não encontrado” (`404` na API real).

## 6. DLQ e reprocessamento auditado

![DLQ e reconciliação](images/04-dlq-reconciliacao.png)

Quando um item estiver na DLQ:

1. Leia o motivo e o número de tentativas.
2. Confira o payload mascarado.
3. Informe quem está solicitando o replay.
4. Informe o motivo operacional.
5. Solicite o reprocessamento.
6. Acompanhe o novo ciclo e o registro de auditoria.

Na demonstração, o replay é simulado localmente. No backend, ele volta o pagamento para `PROCESSING`, incrementa o ciclo, grava ator/motivo/horário no registro da DLQ e cria um novo evento na outbox. Se a causa real persistir em um sistema de produção, o pagamento poderia voltar à DLQ; aqui, o gateway sintético modela recuperação após o primeiro ciclo.

## 7. Reconciliação operacional

O resumo mostra pagamentos por status, valor aprovado, DLQ aberta, eventos pendentes/falhos da outbox e pagamentos parados em processamento.

Ele serve para investigação interna. **Não** é conciliação com extrato bancário, relatório de adquirente ou liquidação financeira.

## 8. Arquitetura em linguagem simples

- **API:** recebe e valida o pedido.
- **Idempotência:** impede duplicar o mesmo pedido.
- **Outbox:** guarda o evento junto com o pagamento para não perdê-lo.
- **Kafka/Redpanda:** transporta o evento de forma assíncrona.
- **Consumidor:** processa o evento e ignora duplicidades terminais.
- **Antifraude:** aplica regras explicáveis.
- **Gateway sintético:** simula aprovação, saldo insuficiente e timeout.
- **DLQ:** guarda falhas que precisam de investigação.
- **Reconciliação:** resume o estado interno para operação.

## 9. Rodar localmente

### Frontend estático

```bash
python3 -m http.server 3000 --directory frontend
```

Abra `http://localhost:3000`.

### Backend completo

```bash
docker compose up --build
```

Abra `http://localhost:8080/`. O Compose é apenas para demonstração local: ele habilita simulações e acesso sem chave. Não exponha essa configuração publicamente.

Fora do ambiente local, configure chaves de cliente e operador e mantenha o acesso sem autenticação desabilitado.

## 10. Roteiro de revisão em 10 minutos

1. Abertura: leia o contexto e confirme o aviso de dados sintéticos.
2. Aprovação: crie e abra a timeline.
3. Antifraude: leia código e explicação.
4. Idempotência: repita a mesma chave e confirme um único pagamento.
5. Timeout: acompanhe retries até a DLQ.
6. Replay: informe ator e motivo.
7. Consulta: busque um ID válido e um inválido.
8. Reconciliação: compare estados e valor aprovado.
9. Arquitetura: localize API, outbox, Kafka, consumidor, antifraude, gateway e DLQ.

## 11. Limitações que devem ficar claras na apresentação

- Nenhum pagamento real é processado.
- A página não está conectada ao backend.
- O gateway e os cenários são sintéticos.
- Antifraude é regra simples, não inteligência de risco de produção.
- Reconciliação é interna, não bancária.
- Não há clientes, resultados comerciais ou métricas de produção para alegar.
