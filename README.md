
# Sensor Arduino API

## 📋 Descrição

Uma API REST robusta desenvolvida com **Spring Boot 3.5.9** e **Java 17** para integração com projetos Arduino. O principal objetivo é **alimentar projetos de Arduino para persistência de dados em banco de dados PostgreSQL**, facilitando a coleta, armazenamento e recuperação de dados de sensores através de uma interface segura e bem estruturada.

A API oferece funcionalidades para:
- Registro e gerenciamento de usuários
- Autenticação segura via JWT (OAuth 2.0)
- Autorização baseada em roles (ADMIN, USER)
- Persistência de eventos de sensores
- Gerenciamento de mensagens (Bipes) entre usuários
- Integração com dispositivos Arduino

---

## 🚀 Tecnologias Utilizadas

- **Java 17**
- **Spring Boot 3.5.9**
- **Spring Security** (OAuth 2.0 / JWT)
- **Spring Data JPA**
- **PostgreSQL**
- **Hibernate**
- **Maven**
- **Docker** (opcional)

---

## 🔧 Instalação e Setup

### Pré-requisitos

- Java 17 ou superior
- Maven 3.8+
- PostgreSQL 12+
- Git

### 1. Clonar o Repositório

```bash
git clone <repository-url>
cd sensor-arduino-api/sensor-api
```

### 2. Configurar o Banco de Dados

Crie um banco PostgreSQL:

```sql
CREATE DATABASE sensor_api;
```

### 3. Gerar Chaves RSA para JWT

Para gerar as chaves pública e privada necessárias para assinatura de tokens JWT:

```bash
cd sensor-api
javac GenerateKeys.java
java GenerateKeys
```

Isso gerará dois arquivos:
- `app.pub` - Chave pública (salvar em `src/main/resources/`)
- `app.key` - Chave privada (salvar em `src/main/resources/`)

### 4. Configurar application.properties

Edite `src/main/resources/application.properties`:

```properties
# JWT Keys
jwt.public.key=classpath:app.pub
jwt.private.key=classpath:app.key

# Aplicação
spring.application.name=sensor-presenca-api

# Banco de Dados PostgreSQL
spring.datasource.url=jdbc:postgresql://localhost:5432/sensor_api
spring.datasource.username=seu_usuario
spring.datasource.password=sua_senha

# JPA/Hibernate
spring.jpa.hibernate.ddl-auto=update
spring.jpa.show-sql=true
spring.jpa.properties.hibernate.format_sql=true
spring.jpa.properties.hibernate.jdbc.time_zone=UTC
spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect
```

### 5. Executar a Aplicação

```bash
mvn clean install
mvn spring-boot:run
```

A API estará disponível em `https://localhost:8443`

### HTTPS

A API só atende **HTTPS na porta 8443** (não há mais HTTP na 8080). O certificado do servidor é emitido por uma CA local, e o keystore PKCS12 fica fora do repositório, em `~/.bipe-pki/server.p12`. Antes de subir:

```bash
export SSL_KEYSTORE_PASSWORD=$(cat ~/.bipe-pki/server.p12.pass)
# opcionais: SSL_KEYSTORE=file:/outro/caminho/server.p12  SERVER_PORT=8443
```

Os clientes (inclusive o firmware do bipe) validam o certificado contra `~/.bipe-pki/ca.pem`. O roteiro para gerar a CA e o certificado está em `docs/HTTPS.md` do repositório [bipe-esp32](https://github.com/ryan-ribeiro/bipe-esp32). No Windows, o `curl` do Git usa o Schannel, que tenta checar revogação e recusa a CA local; use `curl --ssl-no-revoke --cacert ...` ou o `openssl s_client -CAfile ...`.

### 6. Build em Produção

```bash
mvn clean package
java -jar target/sensor-api-1.0.0-SNAPSHOT.jar
```

---

### Porta das placas (mTLS)

Além da 8443, a API abre a **porta 8444, só para as placas**. Ela exige um certificado de cliente emitido pela **CA das placas**, separada da CA que emitiu o certificado do servidor: sem ele, a conexão cai no handshake TLS e não chega ao Spring. Depois, **cada requisição** é autenticada pelo próprio certificado (placa cadastrada e ativa), sem senha e sem JWT, e age em nome do dono com um papel restrito (`SCOPE_DEVICE`). A 8443 continua sem pedir certificado (Swagger, navegador, `curl`).

| Porta | Quem | Autenticação | O que pode chamar |
|---|---|---|---|
| 8443 | Dono (app, Swagger, `curl`) | JWT (`POST /login`) | Tudo que o papel do usuário permite, inclusive gerenciar as placas |
| 8444 | Placa | Certificado da placa, em cada requisição | Só `POST /bipes/enviarBipe`, `GET /bipes/numero`, `GET /bipes/ultimo-numero`, `GET /bipes/check-new-bipes`, `GET /users/destino` e `GET /users/destinos`; o resto dá 403. JWT não vale nesta porta |

Gerenciamento das placas (na 8443, com o JWT do dono):

| Endpoint | Para quê |
|---|---|
| `POST /devices` | Cadastra ou renova a placa a partir do certificado em PEM (`text/plain`) |
| `GET /devices` | Lista as placas do usuário (com o último acesso) |
| `PUT /devices/{id}/ativo?ativo=false` | Revoga (ou reativa com `true`); vale já na próxima requisição da placa |

O truststore da porta (`~/.bipe-pki/devices-truststore.p12`, só com o certificado público da CA das placas) é gerado por `tools/criar-ca-placas.sh`, e o certificado de cada placa por `tools/emitir-cert-placa.sh`, do [bipe-esp32](https://github.com/ryan-ribeiro/bipe-esp32); o passo a passo está em `docs/MTLS.md` de lá. Variáveis opcionais: `DEVICES_ENABLED`, `DEVICES_PORT`, `DEVICES_TRUSTSTORE`, `DEVICES_TRUSTSTORE_PASSWORD`.

## 🔐 Autenticação e Autorização

### Tipo de Autenticação

#### **JWT (JSON Web Token)**

Após fazer login, você recebe um token JWT que deve ser enviado no header:

```
Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9...
```

### Roles e Permissões

A API possui dois roles (convertidos em `SCOPE_...` no token):

| Role | Descrição | Permissões |
|------|-----------|-----------|
| **ADMIN** | Administrador do sistema | Acesso a `/admin/**` |
| **USER** | Usuário regular | Acesso aos endpoints protegidos com `SCOPE_USER` |

---

## 👤 Registro de Usuários

### 1. Registrar Novo Usuário

**Endpoint:** `POST /users`

**Autenticação:** ❌ Não requerida (público)

**Body:**
```json
{
  "username": "seu_usuario",
  "password": "sua_senha",
  "local": "Sala 01",
  "arduino": "arduino_001"
}
```

**Resposta:**
```
Status: 201 Created
```

### Exemplo com cURL:

```bash
curl --cacert ~/.bipe-pki/ca.pem -X POST https://localhost:8443/users \
  -H "Content-Type: application/json" \
  -d '{
    "username": "arduino_user",
    "password": "senha123",
    "local": "Sala 01",
    "arduino": "arduino_001"
  }'
```

---

## 🔑 Login e Autenticação

### 1. Fazer Login

**Endpoint:** `POST /login`

**Autenticação:** ❌ Não requerida (público)

**Body:**
```json
{
  "username": "seu_usuario",
  "password": "sua_senha"
}
```

**Resposta:**
```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9...",
  "expiresIn": 1700000000000
}
```

### Exemplo com cURL:

```bash
curl --cacert ~/.bipe-pki/ca.pem -X POST https://localhost:8443/login \
  -H "Content-Type: application/json" \
  -d '{
    "username": "arduino_user",
    "password": "senha123"
  }'
```

### Usar o Token

Copie o `accessToken` e inclua em todas as requisições subsequentes:

```bash
curl --cacert ~/.bipe-pki/ca.pem -X GET https://localhost:8443/eventos \
  -H "Authorization: Bearer seu_token_aqui"
```

---

## 📡 Rotas da API

### **Autenticação**

| Método | Rota | Descrição | Autenticação |
|--------|------|-----------|--------------|
| POST | `/login` | Fazer login e obter token JWT | ❌ Pública |
| POST | `/users` | Registrar novo usuário | ❌ Pública |

### **Usuários**

| Método | Rota | Descrição | Autenticação | Permissão |
|--------|------|-----------|--------------|-----------|
| GET | `/user` | Obter usuário logado | ✅ JWT | Autenticado |
| GET | `/admin/users` | Listar todos os usuários | ✅ JWT | ADMIN |
| GET | `/users/update-bipe-info` | Atualizar informações de bipe do usuário | ✅ JWT | Autenticado |

**Parâmetros para `/users/update-bipe-info`:**
- `username` (string) - Nome do usuário
- `local` (string) - Localização do sensor
- `arduino` (string) - ID do Arduino

### **Eventos (Dados de Sensores)**

| Método | Rota | Descrição | Autenticação | Permissão |
|--------|------|-----------|--------------|-----------|
| GET | `/eventos/admin/all` | Listar todos os eventos | ✅ JWT | Autenticado |
| GET | `/eventos` | Listar eventos do usuário logado | ✅ JWT | USER |
| GET | `/eventos/{id}` | Obter evento específico por ID | ✅ JWT | Autenticado |
| POST | `/eventos/salvar` | Criar novo evento de sensor | ✅ JWT | USER |
| POST | `/eventos/salvarDadoCasoWiFiCaiu` | Criar evento com suporte a offline | ✅ JWT | USER |
| GET | `/eventos/data-ultimo-evento` | Obter data do último evento | ✅ JWT | USER |
| GET | `/eventos/id-ultimo-evento` | Obter ID do último evento | ✅ JWT | USER |
| GET | `/eventos/ultimo-evento` | Obter último evento por filtro | ✅ JWT | USER |
| GET | `/eventos/ultimo-evento-user` | Obter último evento do usuário | ✅ JWT | USER |

#### Criar Evento (POST /eventos/salvar)

**Body:**
```json
{
  "dados": "{\"temperaturaC\":25.5,\"umidadeRelativa\":65.3}",
  "tipoSensor": "DHT11",
  "local": "Sala 01",
  "arduino": "arduino_001",
  "data": "2024-02-19T10:30:00Z"
}
```

**Resposta:**
```json
{
  "id": 1,
  "userId": "uuid-do-usuario",
  "dados": "{\"temperaturaC\":25.5,\"umidadeRelativa\":65.3}",
  "tipoSensor": "DHT11",
  "local": "Sala 01",
  "arduino": "arduino_001",
  "data": "2024-02-19T10:30:00Z"
}
```

**Status:** 201 Created

**Campos opcionais em `/eventos/salvarDadoCasoWiFiCaiu`:**
- `frequenciaEmMillissegundos` (number)
- `temporizadorFixo` (boolean)
- `counter` (string)
- `data` (string, RFC 3339)

**Parâmetros para `/eventos/data-ultimo-evento`, `/eventos/id-ultimo-evento` e `/eventos/ultimo-evento`:**
- `arduino` (string)
- `tipoSensor` (string)
- `local` (string)

### **Bipes (Mensagens)**

| Método | Rota | Descrição | Autenticação | Permissão |
|--------|------|-----------|--------------|-----------|
| POST | `/bipes/enviarBipe` | Enviar um bipe para outro usuário | ✅ JWT | USER |
| GET | `/bipes/ultimo-bipe` | Obter última mensagem recebida | ✅ JWT | USER |
| GET | `/bipes/id-ultimo-bipe` | Obter ID do último bipe recebido | ✅ JWT | USER |
| GET | `/bipes/hora-ultimo-bipe` | Obter hora do último bipe recebido | ✅ JWT | USER |
| GET | `/bipes` | Obter bipe por ID (query param) | ✅ JWT | USER |
| GET | `/bipes/before` | Obter bipe anterior ao ID informado | ✅ JWT | USER |
| GET | `/bipes/after` | Obter bipe posterior ao ID informado | ✅ JWT | USER |
| GET | `/bipes/check-new-bipes` | Informa se chegou bipe desde a última verificação | ✅ JWT | USER |
| GET | `/bipes/ultimo-numero` | Maior número sequencial de bipe recebido | ✅ JWT | USER |
| GET | `/bipes/numero` | Obter o bipe recebido com o número informado | ✅ JWT | USER |
| GET | `/users/destinos` | Lista de destinos para os aparelhos (texto) | ✅ JWT | USER |
| GET | `/users/destino` | Resolve um par local/arduino no username | ✅ JWT | USER |
| PUT | `/users/anonimo` | Liga/desliga o anonimato do usuário do token | ✅ JWT | USER |

#### Enviar Bipe (POST /bipes/enviarBipe)

**Body:**
```json
{
  "receiverId": "uuid-do-receptor",
  "mensagem": "Mensagem de controle do Arduino",
  "local": "Sala 01",
  "arduino": "arduino_001"
}
```

**Resposta:**
```json
{
  "id": 1,
  "senderId": "uuid-do-remetente",
  "receiverId": "uuid-do-receptor",
  "mensagem": "Mensagem de controle do Arduino",
  "local": "Sala 01",
  "arduino": "arduino_001",
  "createdAt": "2024-02-19T10:30:00Z",
  "updatedAt": "2024-02-19T10:30:00Z"
}
```

**Status:** 201 Created

**Parâmetros para `/bipes/ultimo-bipe`, `/bipes/id-ultimo-bipe` e `/bipes/hora-ultimo-bipe`:**
- `arduino` (string)
- `local` (string)

**Parâmetros para `/bipes`, `/bipes/before` e `/bipes/after`:**
- `id` (string)

#### Verificar novos bipes (GET /bipes/check-new-bipes)

Sem parâmetros: considera os bipes recebidos pelo usuário do token. Responde em texto puro:

- `true`: chegou pelo menos um bipe desde a última verificação;
- `false`: nada novo.

A marca do que já foi informado fica salva no usuário (coluna `ultimo_bipe_verificado_id`), então cada bipe novo gera um único `true`, mesmo com várias verificações ao mesmo tempo ou depois de reiniciar a API. A primeira verificação de um usuário só registra o ponto de partida e responde `false`, para o dispositivo não tocar por bipes antigos ao ligar pela primeira vez. Bipes enviados pelo próprio usuário não contam.

O bipe-esp32 consulta este endpoint a cada 5,5 s e toca o buzzer quando recebe `true`.

#### Número sequencial por destinatário (GET /bipes/ultimo-numero e GET /bipes/numero)

O `id` de um bipe é global (compartilhado por todos os usuários), então os bipes de um destinatário têm ids salteados (202, 330, 335...). Cada bipe também recebe um **`numero`** sequencial por destinatário: 1, 2, 3..., sem buracos.

- Definido pela API no envio: ela trava a linha do destinatário (`SELECT ... FOR UPDATE`) e grava o maior número + 1, então envios simultâneos nunca repetem número. O valor enviado pelo cliente é ignorado.
- Restrição única `uk_bipe_receiver_numero (receiver_id, numero)` no banco.
- Bipes de antes da coluna são numerados automaticamente ao subir a API (em ordem de id, por destinatário).
- Aparece no JSON de todos os endpoints que devolvem um bipe.

`GET /bipes/ultimo-numero`: sem parâmetros; responde em texto puro o maior número recebido pelo usuário do token (`0` se nenhum).

`GET /bipes/numero?n={n}`: devolve o bipe nº `n` do usuário do token, ou `404` se não existir.

O bipe-esp32 usa esses dois endpoints para manter o cache dos últimos bipes (`n+1` para os novos, `n-1` para os antigos) e para buscar os bipes mais antigos que o cache.

#### Remetente no bipe

Todo endpoint que devolve um bipe inclui quem o mandou: `senderUsername`, `senderLocal` e `senderArduino` (do cadastro do remetente). O bipe-esp32 mostra `De: <senderUsername>` e usa o local/arduino para trocar o destinatário para quem mandou.

#### Destinos e anonimato (GET /users/destinos, GET /users/destino, PUT /users/anonimo)

`GET /users/destinos?limite={n}` (padrão 20, máximo 50): texto puro, uma linha por usuário que pode receber bipes, com os campos separados por tab:

```
home256	esp32-01	bipe-destino
lab	esp32-07	ana
```

Ficam de fora: usuários sem local/arduino, **usuários anônimos** e o próprio usuário do token. É a lista que o bipe-esp32 mostra no menu de troca de destinatário.

`GET /users/destino?local={}&arduino={}`: texto puro com o username do dono do par; `404` se ninguém usa esse par, `409` se é o próprio usuário. Anônimos também são resolvidos: o anonimato só esconde o usuário da lista (quem sabe o local/arduino dele ainda pode mandar bipes).

`PUT /users/anonimo?ativo=true|false`: liga ou desliga o anonimato do usuário do token; responde `true`/`false`. Usuários criados antes desta coluna não são anônimos.

### **Debug**

| Método | Rota | Descrição | Autenticação |
|--------|------|-----------|--------------|
| GET | `/debug/echo` | Healthcheck simples da API | ✅ JWT |

---

## 🎯 Exemplo de Fluxo Completo

### 1. Registrar Usuário

```bash
curl --cacert ~/.bipe-pki/ca.pem -X POST https://localhost:8443/users \
  -H "Content-Type: application/json" \
  -d '{
    "username": "meu_arduino",
    "password": "senha_segura",
    "local": "Sala 01",
    "arduino": "arduino_001"
  }'
```

### 2. Fazer Login

```bash
curl --cacert ~/.bipe-pki/ca.pem -X POST https://localhost:8443/login \
  -H "Content-Type: application/json" \
  -d '{
    "username": "meu_arduino",
    "password": "senha_segura"
  }' | jq .
```

Copie o `accessToken` retornado.

### 3. Enviar Evento (Dados de Sensor)

```bash
curl --cacert ~/.bipe-pki/ca.pem -X POST https://localhost:8443/eventos/salvar \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer seu_access_token" \
  -d '{
    "dados": "{\"temperaturaC\":28.5,\"umidadeRelativa\":45.2}",
    "tipoSensor": "DHT11",
    "local": "Sala Principal",
    "arduino": "DHT11_001",
    "data": "2024-02-19T14:30:00Z"
  }'
```

### 4. Listar Seus Eventos

```bash
curl --cacert ~/.bipe-pki/ca.pem -X GET https://localhost:8443/eventos \
  -H "Authorization: Bearer seu_access_token"
```

### 5. Enviar Controle (Bipe)

```bash
curl --cacert ~/.bipe-pki/ca.pem -X POST https://localhost:8443/bipes/enviarBipe \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer seu_access_token" \
  -d '{
    "receiverId": "uuid-do-outro-usuario",
    "mensagem": "Ligar ventilador",
    "local": "Sala Principal",
    "arduino": "DHT11_001"
  }'
```

### 6. Obter Controles Pendentes

```bash
curl --cacert ~/.bipe-pki/ca.pem -X GET "https://localhost:8443/bipes/ultimo-bipe?arduino=DHT11_001&local=Sala%20Principal" \
  -H "Authorization: Bearer seu_access_token"
```

---

## 🤖 Integração com Arduino

### Exemplo com Arduino (DHT11 + WiFi)

```cpp
#include <WiFi.h>
#include <HTTPClient.h>
#include <DHT.h>

#define DHTPIN 4
#define DHTTYPE DHT11
DHT dht(DHTPIN, DHTTYPE);

const char* ssid = "";
const char* password = "";
const char* api_url = "http://seu_servidor:8080";
const char* username = "meu_arduino";
const char* api_password = "senha_segura";

String access_token = "";
unsigned long last_login = 0;
const unsigned long LOGIN_INTERVAL = 3600000; // 1 hora

void setup() {
  Serial.begin(115200);
  dht.begin();
  WiFi.begin(ssid, password);
  
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.println("\nWiFi conectado");
  
  // Login inicial
  login();
}

void loop() {
  // Renovar token se expirou
  if (millis() - last_login > LOGIN_INTERVAL) {
    login();
  }
  
  // Coletar dados
  float temperature = dht.readTemperature();
  float humidity = dht.readHumidity();
  
  if (!isnan(temperature) && !isnan(humidity)) {
    sendData(temperature, humidity);
  }
  
  // Verificar controles pendentes
  checkPendingControls();
  
  delay(300000); // A cada 5 minutos
}

void login() {
  if (WiFi.status() != WL_CONNECTED) return;
  
  HTTPClient http;
  http.begin(String(api_url) + "/login");
  http.addHeader("Content-Type", "application/json");
  
  String payload = "{\"username\":\"" + String(username) + "\",\"password\":\"" + String(api_password) + "\"}";
  int httpCode = http.POST(payload);
  
  if (httpCode == 200) {
    String response = http.getString();
    // Parse JSON para extrair accessToken
    // Você pode usar uma biblioteca JSON como ArduinoJson
    Serial.println("Login bem-sucedido!");
    last_login = millis();
  } else {
    Serial.print("Login falhou: ");
    Serial.println(httpCode);
  }
  
  http.end();
}

void sendData(float temp, float humidity) {
  if (WiFi.status() != WL_CONNECTED) return;
  
  HTTPClient http;
  http.begin(String(api_url) + "/eventos/salvar");
  http.addHeader("Content-Type", "application/json");
  http.addHeader("Authorization", "Bearer " + access_token);
  
  char payload[256];
  snprintf(payload, sizeof(payload),
    "{\"dados\":\"{\\\"temperaturaC\\\":%.2f,\\\"umidadeRelativa\\\":%.2f}\",\"tipoSensor\":\"DHT11\",\"local\":\"Sala 01\",\"arduino\":\"DHT11_001\"}",
    temp, humidity);
  
  int httpCode = http.POST(payload);
  
  if (httpCode == 201) {
    Serial.println("Dados enviados com sucesso!");
  } else {
    Serial.print("Erro ao enviar dados: ");
    Serial.println(httpCode);
  }
  
  http.end();
}

void checkPendingControls() {
  if (WiFi.status() != WL_CONNECTED) return;
  
  HTTPClient http;
  String url = String(api_url) + "/bipes/ultimo-bipe?arduino=DHT11_001&local=Sala%2001";
  
  http.begin(url);
  http.addHeader("Authorization", "Bearer " + access_token);
  
  int httpCode = http.GET();
  
  if (httpCode == 200) {
    String response = http.getString();
    if (response.length() > 0) {
      Serial.print("Comando recebido: ");
      Serial.println(response);
      // Processar comando aqui
      if (response.indexOf("ligar") >= 0) {
        // Ligar equipamento
      } else if (response.indexOf("desligar") >= 0) {
        // Desligar equipamento
      }
    }
  }
  
  http.end();
}
```

### Fluxo de Operação do Arduino

1. **Conectar ao WiFi**
2. **Fazer login** na API para obter token JWT
3. **Coletar dados** do sensor (temperatura, umidade, etc.)
4. **Enviar evento** para a API via `/eventos/salvar`
5. **Verificar controles pendentes** via `/bipes/ultimo-bipe`
6. **Processar mensagens** de controle recebidas
7. **Renovar token** a cada 1 hora (ou conforme necessário)

---

## 🐳 Docker (Opcional)

### Build da Imagem

```bash
cd sensor-api/docker
docker build -t sensor-api:1.0.0 .
```

### Executar com Docker Compose

```bash
docker-compose up -d
```

Edite `docker-compose.yaml` para configurar variáveis de ambiente.

---

## 📊 Estrutura do Banco de Dados

### Tabelas Principais

- **tb_users** - Usuários registrados
- **tb_roles** - Papéis (ADMIN, USER)
- **tb_user_roles** - Relação usuários/roles
- **tb_evento** - Eventos/medições de sensores
- **tb_bipe** - Mensagens entre usuários

### User

```sql
CREATE TABLE tb_users (
  user_id UUID PRIMARY KEY,
  username VARCHAR(100) UNIQUE NOT NULL,
  password VARCHAR(255) NOT NULL,
  local VARCHAR(100),
  arduino VARCHAR(100),
  created_at TIMESTAMP,
  updated_at TIMESTAMP
);
```

### Roles e Relacionamento

```sql
CREATE TABLE tb_roles (
  role_id BIGSERIAL PRIMARY KEY,
  name VARCHAR(50) NOT NULL
);

CREATE TABLE tb_user_roles (
  user_id UUID NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id)
);
```

### Evento

```sql
CREATE TABLE tb_evento (
  id BIGSERIAL PRIMARY KEY,
  user_id UUID NOT NULL,
  tp_sensor VARCHAR(100),
  local VARCHAR(100),
  arduino VARCHAR(100),
  dados TEXT,
  dt_evento TIMESTAMP,
  counter VARCHAR(100),
  frequencia_em_millissegundos BIGINT,
  temporizador_fixo BOOLEAN,
  FOREIGN KEY (user_id) REFERENCES tb_users(user_id)
);
```

### Bipe

```sql
CREATE TABLE tb_bipe (
  id BIGSERIAL PRIMARY KEY,
  mensagem TEXT,
  local_sender VARCHAR(100),
  arduino_sender VARCHAR(100),
  local VARCHAR(100) NOT NULL,
  arduino VARCHAR(100) NOT NULL UNIQUE,
  sender_id UUID NOT NULL,
  receiver_id UUID NOT NULL,
  created_at TIMESTAMP NOT NULL,
  updated_at TIMESTAMP NOT NULL,
  FOREIGN KEY (sender_id) REFERENCES tb_users(user_id),
  FOREIGN KEY (receiver_id) REFERENCES tb_users(user_id)
);
```

---

## 🧪 Testes

Execute os testes com Maven:

```bash
mvn test
```

---

## 📝 Notas Importantes

### Sobre Arduino e Sincronização de Tempo

Para Arduino **sem relógio RTC** em modo datalogger:

1. Se o WiFi falhar, o Arduino não consegue sincronizar a hora
2. Ao reconectar, envie os dados com timestamp aproximado (baseado no clock do MCU)
3. A API pode receber e salvar os eventos com os timestamps recebidos
4. Considere usar um **módulo RTC** (DS3231) para melhor precisão

### Segurança

- Sempre use HTTPS em produção
- Mantenha as chaves privadas seguras
- Regenere as chaves periodicamente
- Use senhas fortes para usuários
- Configure CORS adequadamente para sua origem
- As senhas são salvas com hash BCrypt

### CORS Configurado

Por padrão, o CORS está liberado para qualquer origem e métodos comuns. Ajuste em `SecurityConfig.java` se precisar restringir.

---

## 🤝 Contribuindo

1. Faça um fork do projeto
2. Crie uma branch para sua feature (`git checkout -b feature/MinhaFeature`)
3. Commit suas mudanças (`git commit -m 'Adiciona MinhaFeature'`)
4. Push para a branch (`git push origin feature/MinhaFeature`)
5. Abra um Pull Request

---

## 📄 Licença

Este projeto está sob a licença MIT. Veja o arquivo LICENSE para mais detalhes.

---

## ✉️ Suporte

Para dúvidas ou problemas, abra uma issue no repositório ou entre em contato com o desenvolvedor.

---

**Desenvolvido por:** Ryan Ribeiro  
**Última atualização:** Fevereiro de 2026  
**Versão:** 1.0.0
