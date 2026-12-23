# Customer Service

Clientes, veículos e seus vínculos seguem as restrições de exclusão verificadas na Fase 3, conforme a ADR-234. As exclusões de cliente e veículo estão implementadas condicionalmente e aguardam validação distribuída. A inativação mantém os dados e propaga o status conforme a ADR-169.

O repositório inclui reservas de abertura de OS e uma exclusão condicional de veículo, descritas nas ADRs 233 e 235. A integração, a migration V9 e os cenários de concorrência precisam de validação na AWS antes da habilitação.

A consulta interna de dados para a OS é habilitada por `CUSTOMER_OS_CONSULTA_TOKEN` e usa credencial exclusiva no cabeçalho `X-DGCar-Service-Token`. A rota e a configuração correspondente do OS estão descritas na ADR-238. Os manifestos referenciam opcionalmente o Secret `customer-consulta-os`; ele deve ser criado pela gestão de segredos do ambiente.

`DELETE /v1/veiculos/{id}` está disponível para ATENDENTE e GESTOR quando `CUSTOMER_OS_BASE_URL`, `CUSTOMER_OS_VINCULOS_TOKEN` e `CUSTOMER_OS_ABERTURAS_TOKEN` estão configurados. O token de vínculos deve corresponder a `OS_CUSTOMER_VINCULOS_TOKEN` no OS. A operação recusa veículos com OS ou reserva de abertura pendente ou confirmada; se a consulta ao OS falhar, não exclui o veículo. A reserva cancelada é preservada pela migration V9. Habilite somente após garantir que todas as instâncias do OS utilizem o protocolo de reserva e após validar a integração, credenciais, rede e concorrência na AWS; versões que não observem esse protocolo comprometem a proteção.

`DELETE /v1/clientes/{id}` usa a mesma configuração e perfis. A exclusão é recusada quando há veículo, OS ou reserva ativa; falha na consulta ao OS impede a operação. A migration V10 preserva histórico, outbox e referências de reservas canceladas. O evento de status EXCLUIDO informa ao Identity a desativação da conta e a liberação do login para novo provisionamento. Sua aplicação é eventual e não revoga tokens já emitidos. Implante primeiro o Identity compatível com esse evento; valide migrations, propagação, recadastro e concorrência na AWS, conforme ADR-236.

Os endpoints de atualização aceitam os corpos reduzidos e os corpos completos correspondentes à Fase 3. Documento e CEP do cliente, bem como placa e clienteId do veículo, são validados quando informados e preservados na gravação. Os detalhes constam no OpenAPI e nas ADRs 168 e 173; a escrita com banco real permanece pendente de validação.

Com `CUSTOMER_OS_ABERTURAS_TOKEN` configurado, a API interna oferece `PUT /interno/v1/reservas-abertura/{requisicaoId}` com `clienteId` e `veiculoId`, `GET` no mesmo caminho e `POST /interno/v1/reservas-abertura/{requisicaoId}/confirmacao` com `osId`. Os identificadores de requisição e OS são UUIDs; a credencial exclusiva de 32 a 256 caracteres alfanuméricos, `_` ou `-` é enviada no cabeçalho `X-DGCar-Service-Token` e deve diferir de `CUSTOMER_INTERNAL_TOKEN`. Repetições compatíveis são idempotentes. O cancelamento interno é habilitado separadamente por `CUSTOMER_OS_CANCELAMENTO_TOKEN` e exige implantação coordenada e barreira encerrada no OS; ainda não deve ser ativado antes da validação. O tráfego exige proteção de rede e transporte. A API de abertura do OS exige a credencial de reserva correspondente; o fluxo ainda não foi validado com PostgreSQL nem entre serviços na AWS.

Os manifestos de Customer e OS referenciam o Secret `customer-reserva-abertura`, chave `token`, para a reserva. Esse Secret deve ser criado no namespace por meio da gestão de segredos do ambiente; o valor não está nos manifestos. A referência e a comunicação entre pods ainda precisam de validação na AWS.

Em 17/12/2026, `mvn -B -ntp clean package` aprovou 15 testes sem ignorados e JaCoCo registrou 354/372 linhas (95,16%). As probes `/live` e `/ready` são habilitadas por `CUSTOMER_HEALTH_ENABLED=true`; a perda do PostgreSQL foi testada no kind. A ADR-200 registra decisões e limites. O relatório local não comprova pipeline remoto.

Base local para clientes, veículos e status cadastral em PostgreSQL próprio. O cadastro inicial e as alterações de status registram um evento na mesma transação. O publicador usa RabbitMQ com confirmação e entrega pelo menos uma vez; consumidores devem ser idempotentes.

Com a API habilitada, `CUSTOMER_HTTP_BIND` escolhe a interface de escuta: `127.0.0.1` (padrão) ou `0.0.0.0` para rede entre processos/pods. A segunda opção expõe todas as rotas da API nas interfaces do processo e requer proteção de rede e transporte; a autorização existente continua necessária. Veja ADR-187 em `dgcar-fase4-docs`.

O Dockerfile e `k8s/deployment.yaml` preparam a execução local; a configuração `customer-conexoes` e a chave pública `customer-chave-publica` devem ser criadas como Secrets no namespace isolado. O manifesto possui probes TCP, que não comprovam banco nem publicação. A ADR-188 registra a validação parcial e os requisitos de proteção de rede e transporte.

`CustomerRepository` permite cadastrar clientes e veículos, alterar status e republicar o estado atual de um cliente para reconstruir projeções. A republicação deve ocorrer depois do provisionamento da fila do Identity; ainda não existe varredura automática nem operação autenticada.

O Customer exige e-mail de contato válido no cadastro e permite sua atualização pelo repositório. A migration V3 exige a correção prévia de clientes antigos sem e-mail válido; a alteração do contato não gera evento de status. A consulta interna é habilitada por `CUSTOMER_INTERNAL_TOKEN` e exige essa credencial no cabeçalho `X-DGCar-Service-Token`, conforme OpenAPI e ADR-142. O segredo deve ser aleatório e exclusivo, com 32 a 256 caracteres alfanuméricos, `_` ou `-`. A escuta usa loopback por padrão e segue `CUSTOMER_HTTP_BIND` quando configurada.

A API local também oferece `POST /v1/clientes` com `documento`, `nome` e `email` obrigatórios e `telefone` e `cep` opcionais, e `POST /v1/veiculos` com `clienteId`, `placa`, `marca`, `modelo` e `ano`, para ATENDENTE ou GESTOR. CPF/CNPJ é validado e normalizado; documentos duplicados são rejeitados. A V4 mantém clientes anteriores sem documento para conciliação posterior, sem preencher valores fictícios. O cadastro de cliente grava o evento de status na outbox; sua entrega depende do publicador. Consulte o OpenAPI e as ADRs 164 e 165. Ainda faltam operações cadastrais da Fase 3.

O cadastro também aceita `logradouro`, `bairro`, `cidade` e `uf`. Se pelo menos um desses campos tiver conteúdo, o endereço informado e o CEP recebido são preservados, sem consultar o ViaCEP; caso contrário, a consulta por CEP mantém o comportamento já documentado.

As respostas de criação incluem os dados criados e o identificador. O comportamento HTTP com PostgreSQL ainda precisa ser validado; veja ADR-164.

Quando o cadastro informa CEP, o Customer consulta o ViaCEP e armazena CEP, logradouro, bairro, cidade e UF quando disponíveis. A falha da consulta não impede o cadastro: o CEP e os campos de endereço permanecem nulos, como na Fase 3. `CUSTOMER_VIACEP_URL` permite configurar a base, padrão `https://viacep.com.br/ws/`. A migration V6 adiciona os campos de endereço e precisa ser aplicada no deploy. Atualizações de contato preservam o endereço. Consulte a ADR-218; a integração externa e o deploy ainda precisam de validação na AWS.

ATENDENTE ou GESTOR pode solicitar nova consulta do CEP existente com `POST /v1/clientes/{id}/endereco/atualizacao`, sem corpo. Se não houver CEP válido, a resposta é 409; se o provedor não retornar um endereço válido, é 503 e o endereço anterior é preservado. A operação é individual e não altera o CEP.

Para endereços totalmente ausentes, `POST /v1/clientes/enderecos/reprocessamento?aposId=0&limite=10` processa uma página de até 20 clientes. A resposta indica o resultado por cliente e, quando houver mais registros, o próximo cursor. Itens `NAO_OBTIDO` podem ser tentados novamente repetindo a página. A execução não é transacional entre clientes nem forma snapshot; em erro do banco, resultados anteriores podem ter sido gravados. Não há execução automática nem histórico das alterações.

As consultas `GET /v1/clientes/{id}` e `GET /v1/clientes/documento/{documento}` exigem perfil ATENDENTE ou GESTOR; a segunda aceita CPF ou CNPJ com ou sem formatação. A barra do CNPJ formatado deve ser codificada como `%2F`; sua passagem por proxies ainda precisa ser validada na AWS. As respostas não permitem cache. A ADR-166 registra os limites de exposição de dados e a necessidade de evitar documentos em logs operacionais.

As respostas de cliente incluem `tipoDocumento` e `statusCliente`, mantendo `status` para os consumidores atuais. O documento é armazenado normalizado e apresentado formatado como na Fase 3. O Identity aceita as duas apresentações; publique sua versão compatível antes da versão do Customer. A integração entre serviços na AWS permanece pendente.

`GET /v1/clientes` lista clientes por ID crescente. `limite` é opcional, de 1 a 100 (padrão 50); para continuar, informe o último ID retornado em `aposId`. Uma página vazia indica que não há mais registros naquele momento. A paginação não representa um snapshot; a ADR-167 descreve o contrato.

`PUT /v1/clientes/{id}` atualiza nome, telefone e e-mail, preservando documento, CEP e status. O telefone omitido ou nulo remove o valor anterior. A operação exige ATENDENTE ou GESTOR e não gera evento de alteração de status; veja ADR-168.

`POST /v1/clientes/{id}/documento` associa um CPF ou CNPJ a cadastro anterior sem documento. Repetir o mesmo valor é aceito; um documento diferente ou pertencente a outro cliente resulta em conflito. A associação exige verificação operacional da titularidade e não fornece auditoria específica nem conciliação em lote; veja ADR-174.

`POST /v1/clientes/{id}/inativacao` inativa o cadastro e publica a intenção de mudança pela outbox; chamadas repetidas não geram novo evento de status. A propagação ao Identity é eventual e tokens já emitidos não são revogados por essa operação. A inativação preserva os dados e não implementa exclusão; veja ADR-169.

`GET /v1/veiculos/{id}` consulta identificador, cliente, nome do cliente, placa, marca, modelo e ano para ATENDENTE ou GESTOR. A listagem e a atualização também retornam o nome do cliente. O cadastro HTTP exige marca, modelo e ano e normaliza a placa; a consulta desses campos com PostgreSQL ainda precisa de validação. Veja ADRs 170 e 171.

`GET /v1/veiculos/placa/{placa}` consulta o mesmo recurso por placa, com ou sem hífen e sem distinção entre maiúsculas e minúsculas. A abertura completa da OS ainda precisa integrar essa consulta.

`GET /v1/veiculos` e `GET /v1/veiculos/cliente/{clienteId}` listam veículos por ID crescente. A paginação utiliza `aposId` e `limite` de 1 a 100, com padrão 50, conforme a ADR-172. Um cliente sem veículos resulta em lista vazia.

`PUT /v1/veiculos/{id}` atualiza marca, modelo e ano, preservando placa e cliente vinculado. A operação exige ATENDENTE ou GESTOR; veja ADR-173.

Antes de aplicar a V5 em banco existente, verifique colisões com `SELECT replace(upper(placa), '-', '') AS placa_normalizada, count(*) FROM customer_veiculos GROUP BY 1 HAVING count(*) > 1`. A migration interrompe e reverte se houver colisões; concilie os registros reais antes de aplicá-la. Não preencha marca, modelo ou ano com valores fictícios.

Antes de aplicar a V3 em banco existente, identifique os registros a corrigir com `SELECT id FROM customer_clientes WHERE email IS NULL OR email <> trim(email) OR email !~ '^[^@[:space:]]+@[^@[:space:]]+$'`. Corrija os endereços reais no Customer; a migration não os preenche automaticamente.

O processo local executa migrações e publica a outbox quando `CUSTOMER_RABBIT_URI` é configurada. São obrigatórios `CUSTOMER_JDBC_URL`, `CUSTOMER_DB_USER` e `CUSTOMER_DB_PASSWORD`. `CUSTOMER_HTTP_LOCAL=true` habilita a consulta de elegibilidade na interface `127.0.0.1`, porta `CUSTOMER_HTTP_PORT` (padrão 8083), conforme `openapi/customer-service.yaml` e ADR-119. Exige token de ATENDENTE ou GESTOR e configuração explícita de `CUSTOMER_PUBLIC_KEY_FILE` (chave pública X.509 PEM), `CUSTOMER_TOKEN_ISSUER`, `CUSTOMER_TOKEN_AUDIENCE` e `CUSTOMER_TOKEN_KEY_ID`, alinhados ao Identity. A base não está pronta para implantação; veja a ADR-120. O JAR é gerado por `mvn package`; os testes de integração exigem Docker.

Na execução local de `mvn test` em 12/12/2026, após a inclusão dos cenários concorrentes de documento, os doze testes passaram, sem testes ignorados. O JaCoCo registrou 324 de 336 linhas (96,43%) e 367 de 503 desvios (72,96%). O relatório é gerado em `target/site/jacoco/index.html`.
