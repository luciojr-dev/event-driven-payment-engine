# Motor de Pagamentos

*Processamento assíncrono orientado a eventos*

**Pagamentos que não cobram duas vezes — mesmo quando tudo falha.**

Projeto-vitrine de conhecimento sobre processamento de pagamento: um motor de pagamentos assíncrono que recebe o pedido uma única vez, processa por eventos e, quando o gateway falha, tenta de novo com calma — sem perder o pagamento e sem duplicar a cobrança. Cada decisão fica registrada e explicável.

> **Escopo honesto:** projeto de portfólio/demonstração com dados sintéticos, feito para mostrar conhecimento — não é um produto para escalar nem para uso com clientes. O gateway é simulado; nenhuma adquirente, banco ou cliente real é acessado e nenhum dinheiro se move. A página em `frontend/` é uma demonstração interativa local, sem backend conectado. O backend, quando executado com Docker Compose, usa PostgreSQL e Redpanda reais no ambiente de desenvolvimento.

> O repositório mantém o nome técnico original (`event-driven-payment-engine`) para preservar os links existentes; **Motor de Pagamentos** é o nome de exibição do projeto.

## Como funciona, em 3 passos

1. **Recebe uma vez só** — cada pedido chega com uma `Idempotency-Key`; se a rede repetir a requisição, o sistema devolve o pagamento original em vez de cobrar de novo.
2. **Processa por eventos** — pagamento, registro de idempotência e evento da outbox são gravados na mesma transação; um relay publica em `payments.v1` e o consumidor aplica antifraude explicável antes de chamar o gateway sintético.
3. **Falha sem perder nada** — timeout gera retry durável com backoff; ao esgotar as tentativas, o pagamento vai para a DLQ e pode ser reprocessado com auditoria (ator, motivo e horário). A reconciliação operacional resume estados, valor aprovado, DLQ, outbox e pagamentos parados.

Stack: **Java 21 + Spring Boot**, **PostgreSQL**, **Kafka/Redpanda**, **transactional outbox**, **idempotência com fingerprint**, **antifraude explicável**, **retries duráveis** e **DLQ com reprocessamento auditado**.

## Para quem é

- **Engenharia backend:** idempotência, outbox, máquina de estados, consumo at-least-once e tratamento de falhas.
- **Operação financeira:** consulta de status, motivos de decisão, DLQ, replay auditado e resumo de reconciliação interna.
- **Produto/demonstração:** cenários reproduzíveis de aprovação, antifraude, saldo insuficiente, timeout, duplicidade e rajada.

## Demonstração interativa

A pasta [`frontend/`](frontend/) contém uma página estática e minimalista, sem chaves de API e sem dependências pagas, preparada para publicação futura em hospedagem estática como a Vercel. Ela abre com o contexto do problema, explica o funcionamento em 3 passos e guia **um cenário por vez** (aprovação, antifraude, saldo insuficiente, cobrança duplicada, falha → DLQ e rajada); os detalhes técnicos ficam em seções expansíveis. Usa dados sintéticos no navegador e **não** está conectada ao backend Java.

Para revisar os cenários passo a passo, veja o [guia de uso](docs/user-guide.md).

### Abertura e contexto

![Abertura da demonstração com o problema em uma frase](docs/images/01-visao-geral.png)

### Demonstração guiada e timeline

![Cenário guiado com decisão e linha do tempo](docs/images/02-detalhe-pagamento.png)

### Antifraude e idempotência

![Detalhes de antifraude e idempotência](docs/images/03-antifraude-idempotencia.png)

### DLQ, reprocessamento e reconciliação

![DLQ, reprocessamento auditado e reconciliação](docs/images/04-dlq-reconciliacao.png)

## Arquitetura

```mermaid
flowchart LR
    Client[Cliente] -->|POST /api/v1/payments<br/>Idempotency-Key| API[Spring Boot API]
    API -->|mesma transação| DB[(PostgreSQL)]
    DB --> Outbox[Transactional outbox]
    Outbox --> Relay[Outbox relay]
    Relay --> Kafka[(Kafka / Redpanda<br/>payments.v1)]
    Kafka --> Consumer[Payment consumer]
    Consumer --> Antifraud[Antifraude explicável]
    Antifraud --> Gateway[Gateway sintético]
    Gateway -->|aprovado / recusado| DB
    Gateway -->|timeout| Retry[Retry durável na outbox]
    Retry --> Relay
    Gateway -->|tentativas esgotadas| DLQ[(DLQ + dlq_records)]
    Operator[Operador] -->|replay com ator e motivo| API
    API --> Reconciliation[Resumo de reconciliação]
```

### Decisões principais

- **Transactional outbox:** evita perder o evento entre gravar no banco e publicar no Kafka.
- **Entrega at-least-once:** eventos podem ser repetidos; o consumidor ignora duplicidades em estados terminais e a máquina de estados bloqueia transições inválidas.
- **Idempotência com fingerprint:** repetir a mesma chave com os mesmos dados retorna o pagamento original; reutilizar a chave com dados diferentes retorna conflito.
- **Retry fora da memória:** novas tentativas são agendadas na outbox com backoff, sem bloquear a partição com `sleep` e sem depender de um mapa em memória.
- **Antifraude explicável:** regras determinísticas retornam código e explicação, como `AMOUNT_ABOVE_LIMIT` e `VELOCITY_LIMIT`.
- **DLQ auditável:** o registro guarda motivo, payload mascarado, tentativas, status e dados do último replay.
- **Acesso por papel:** chave de cliente para operações comuns e chave de operador para DLQ, reconciliação, simulações, Swagger e métricas. Sem chaves configuradas, a API falha fechada, exceto na demonstração local explicitamente habilitada.
- **Observabilidade:** correlation ID, logs sem payload bruto de DLQ, health check e métricas Micrometer/Prometheus.

## Como rodar o backend localmente

Pré-requisitos: Docker e Docker Compose.

```bash
git clone https://github.com/luciojr-dev/event-driven-payment-engine.git
cd event-driven-payment-engine
docker compose up --build
```

Serviços locais:

- API e dashboard embutido: `http://localhost:8080/`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health: `http://localhost:8080/actuator/health`
- PostgreSQL: porta `5432`
- Redpanda/Kafka: porta `9092`

O Compose habilita, **somente para demonstração local**, acesso sem chave e os cenários sintéticos. Não reutilize essa configuração em ambiente compartilhado ou público. Fora do Compose, configure `PAYMENT_API_KEY` e `PAYMENT_OPERATOR_KEY`, mantenha `PAYMENT_ALLOW_UNAUTHENTICATED=false` e desabilite `PAYMENT_SIMULATION_ENABLED` se os presets não forem necessários.

## Como rodar o frontend estático

Não é necessário instalar dependências. Sirva a pasta `frontend/` com qualquer servidor estático local, por exemplo:

```bash
python3 -m http.server 3000 --directory frontend
```

Depois abra `http://localhost:3000`. A interface continuará sendo uma simulação com dados sintéticos; ela não chama a API Java.

## Exemplos da API

### Criar pagamento

Use apenas cartão sintético de teste. Em um sistema real, dados de cartão devem ser tokenizados pelo provedor e não trafegar diretamente por esta API.

```bash
curl -i -X POST http://localhost:8080/api/v1/payments \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-payment-0001" \
  -d '{
    "customer_id": "cust_demo_001",
    "amount": 189.90,
    "currency": "BRL",
    "payment_method": "CREDIT_CARD",
    "card": {
      "holder_name": "CLIENTE DEMONSTRACAO",
      "card_number": "4111111111111111",
      "expiration_date": "12/30",
      "cvv": "123"
    }
  }'
```

Resposta esperada: `HTTP 202 Accepted`, com `paymentId` e status inicial `PROCESSING`.

### Consultar pagamento

```bash
curl http://localhost:8080/api/v1/payments/{paymentId}
```

### Listar pagamentos

```bash
curl "http://localhost:8080/api/v1/payments?status=APPROVED&page=0&size=20"
```

### Consultar DLQ e reconciliação

Estes endpoints exigem papel de operador fora da demonstração local:

```bash
curl http://localhost:8080/api/v1/payments/dlq
curl http://localhost:8080/api/v1/payments/reconciliation/summary
```

### Reprocessar um item da DLQ

```bash
curl -i -X POST http://localhost:8080/api/v1/payments/dlq/{recordId}/replay \
  -H "Content-Type: application/json" \
  -d '{
    "actor": "operador.demo",
    "reason": "Causa temporária investigada; novo ciclo autorizado"
  }'
```

## Cenários de demonstração

Com a simulação habilitada no ambiente local:

| Cenário | Como disparar | Resultado esperado |
|---|---|---|
| Aprovação | `POST /api/v1/payments/simulate/preset/approve` | Pagamento segue para `APPROVED` pelo gateway sintético |
| Antifraude | `POST /api/v1/payments/simulate/preset/antifraud` | `REJECTED_ANTIFRAUD`, código `AMOUNT_ABOVE_LIMIT` |
| Saldo insuficiente | `POST /api/v1/payments/simulate/preset/insufficient-funds` | `REJECTED_INSUFFICIENT_FUNDS` |
| Timeout e DLQ | `POST /api/v1/payments/simulate/preset/timeout-dlq` | Retries duráveis e, ao esgotar, `FAILED_SENT_TO_DLQ` |
| Idempotência | `POST /api/v1/payments/simulate/preset/idempotent-repeat` | Duas chamadas, um único `paymentId` |
| Rajada | `POST /api/v1/payments/simulate/burst/10` | Até 50 pagamentos sintéticos registrados para processamento assíncrono |

Na demonstração estática, os mesmos cenários são simulados no navegador para facilitar a revisão visual sem subir a infraestrutura.

## Testes

```bash
mvn test
```

A suíte unitária cobre criação com outbox, repetição idempotente, conflito de chave, cartão inválido, antifraude, timeout sintético, duplicidade em estado terminal e replay auditado da DLQ. O workflow de CI executa `mvn -B test` em push e pull request.

## Limitações honestas

- O gateway é sintético; não há adquirente, Pix real, boleto real, liquidação ou movimentação de dinheiro.
- Antifraude é baseada em regras simples de valor e velocidade; não é um modelo de risco de produção.
- A autenticação por chave de API é um controle proporcional para demonstração. Produção exigiria identidade, autorização, rotação de segredos, rate limiting e controles adicionais.
- A reconciliação resume o banco interno; não concilia com extrato bancário ou relatório de adquirente.
- O schema ainda pode ser criado/atualizado pelo Hibernate na demonstração. Produção deve usar migrações versionadas e `ddl-auto=validate`.
- A outbox garante publicação posterior, mas a entrega continua at-least-once; consumidores precisam permanecer idempotentes.
- A página em `frontend/` não está conectada ao backend e não representa telemetria ao vivo.
- Não há alegação de conformidade PCI DSS, LGPD, escala, latência ou uso por clientes reais.

## Roteiro rápido de demonstração

1. Abra a demonstração, leia o contexto em uma frase e explique que os dados são sintéticos.
2. Execute aprovação e abra o detalhe/timeline.
3. Execute antifraude e mostre código e explicação da decisão.
4. Execute idempotência duas vezes com a mesma chave e confirme um único pagamento.
5. Execute timeout, acompanhe retries e a chegada à DLQ.
6. Solicite replay informando ator e motivo.
7. Consulte a reconciliação e diferencie resumo interno de conciliação bancária real.
8. Mostre a arquitetura e aponte onde outbox, Kafka, antifraude e gateway sintético entram.

## Autor

**Lucio Junior**  
GitHub: [luciojr-dev](https://github.com/luciojr-dev)
