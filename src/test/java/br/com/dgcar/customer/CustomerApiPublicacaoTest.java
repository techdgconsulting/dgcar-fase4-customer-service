package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;

import br.com.dgcar.customer.security.AutorizadorLocal;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rabbitmq.client.ConnectionFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class CustomerApiPublicacaoTest {
    @Container static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container static final GenericContainer<?> rabbit = new GenericContainer<>("rabbitmq:3.13-alpine")
        .withEnv("RABBITMQ_DEFAULT_USER", "testuser").withEnv("RABBITMQ_DEFAULT_PASS", "testpass")
        .withExposedPorts(5672).waitingFor(Wait.forLogMessage(".*Server startup complete.*\\n", 1));

    private PGSimpleDataSource banco() {
        var db = new PGSimpleDataSource();
        db.setURL(postgres.getJdbcUrl()); db.setUser(postgres.getUsername()); db.setPassword(postgres.getPassword());
        Flyway.configure().dataSource(db).load().migrate();
        return db;
    }

    @Test void prontidaoVerificaPostgresERabbit() throws Exception {
        var db=banco();db.setConnectTimeout(2);
        var broker=new ConnectionFactory();broker.setHost(rabbit.getHost());broker.setPort(rabbit.getMappedPort(5672));broker.setUsername("testuser");broker.setPassword("testpass");broker.setConnectionTimeout(2000);
        try(var connection=broker.newConnection();var channel=connection.createChannel()){channel.exchangeDeclare("dgcar.eventos.v1","topic",true);}
        try(var health=HealthServer.start(0,()->true,db,broker)){assertEquals(200,healthStatus(health,"/ready"));}
        var offline=new PGSimpleDataSource();offline.setURL("jdbc:postgresql://127.0.0.1:1/test");offline.setConnectTimeout(1);
        try(var health=HealthServer.start(0,()->true,offline,broker)){assertEquals(200,healthStatus(health,"/live"));assertEquals(503,healthStatus(health,"/ready"));}
        var semBroker=new ConnectionFactory();semBroker.setHost("127.0.0.1");semBroker.setPort(1);semBroker.setConnectionTimeout(1000);
        try(var health=HealthServer.start(0,()->true,db,semBroker)){assertEquals(503,healthStatus(health,"/ready"));}
    }
    private static int healthStatus(HealthServer server,String path)throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.port()+path)).GET().build();
        return HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static KeyPair chave() throws Exception {
        var gerador = KeyPairGenerator.getInstance("RSA"); gerador.initialize(2048); return gerador.generateKeyPair();
    }

    private static String token(KeyPair par, String perfil, Instant emitido) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer("identity").audience("customer")
            .subject(UUID.randomUUID().toString()).jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(emitido)).notBeforeTime(Date.from(emitido))
            .expirationTime(Date.from(emitido.plusSeconds(300))).claim("perfil", perfil);
        if (perfil.equals("CLIENTE")) claims.claim("clienteId", 1);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID("chave-1").build(), claims.build());
        jwt.sign(new RSASSASigner(par.getPrivate())); return "Bearer " + jwt.serialize();
    }

    private static HttpResponse<String> requisicao(HttpClient http, int porta, String caminho, String token, boolean post) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho));
        if (token != null) builder.header("Authorization", token);
        if (post) builder.POST(HttpRequest.BodyPublishers.noBody()); else builder.GET();
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void carregaChavePublicaERejeitaConfiguracaoInvalida(@TempDir Path diretorio) throws Exception {
        var par = chave();
        Path pem = diretorio.resolve("public.pem");
        Files.writeString(pem, "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(par.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----\n");
        var autorizador = AutorizadorLocal.configurar(pem.toString(), "identity", "customer", "chave-1");
        assertEquals(AutorizadorLocal.Resultado.AUTORIZADO, autorizador.autorizar(List.of(token(par, "GESTOR", Instant.now()))));
        assertEquals(AutorizadorLocal.Resultado.NAO_AUTENTICADO, autorizador.autorizar(List.of()));
        assertEquals(AutorizadorLocal.Resultado.NAO_AUTENTICADO, autorizador.autorizar(List.of("Basic invalido")));
        Files.writeString(pem, "chave inválida");
        assertThrows(IllegalArgumentException.class, () -> AutorizadorLocal.configurar(pem.toString(), "identity", "customer", "chave-1"));
        assertThrows(IllegalArgumentException.class, () -> new AutorizadorLocal((RSAPublicKey) par.getPublic(), "", "customer", "chave-1", Clock.systemUTC()));
    }

    @Test void iniciaProcessoComBancoERecusaConfiguracaoAusente(@TempDir Path diretorio) throws Exception {
        banco();
        Path saida = diretorio.resolve("customer.log");
        var comando = new java.util.ArrayList<String>();
        comando.add(Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString());
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(a -> a.startsWith("-javaagent:") && a.contains("jacoco")).findFirst()
            .ifPresent(a -> comando.add(a.substring(0, a.indexOf('=')) + "=destfile=" + Path.of("target", "jacoco-processo.exec").toAbsolutePath() + ",append=true"));
        comando.add("-cp"); comando.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
        comando.add(CustomerApplication.class.getName());
        var builder = new ProcessBuilder(comando).redirectErrorStream(true).redirectOutput(saida.toFile());
        builder.environment().keySet().removeIf(k -> k.startsWith("CUSTOMER_"));
        builder.environment().put("CUSTOMER_JDBC_URL", postgres.getJdbcUrl());
        builder.environment().put("CUSTOMER_DB_USER", postgres.getUsername());
        builder.environment().put("CUSTOMER_DB_PASSWORD", postgres.getPassword());
        var processo = builder.start();
        try {
            assertTrue(processo.waitFor(60, TimeUnit.SECONDS), "Customer não encerrou após a inicialização");
            assertEquals(0, processo.exitValue());
            assertTrue(Files.readString(saida).contains("Customer: publicador desativado"));
        } finally { if (processo.isAlive()) processo.destroyForcibly(); }
        builder.environment().remove("CUSTOMER_JDBC_URL");
        processo = builder.start();
        try {
            assertTrue(processo.waitFor(30, TimeUnit.SECONDS), "Customer não recusou configuração ausente");
            assertEquals(1, processo.exitValue());
            assertTrue(Files.readString(saida).contains("Falha ao iniciar Customer"));
        } finally { if (processo.isAlive()) processo.destroyForcibly(); }

        var par = chave(); Path publica = diretorio.resolve("public.pem");
        Files.writeString(publica, "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(par.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----\n");
        int porta; try (var socket = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) { porta = socket.getLocalPort(); }
        comando.set(comando.size() - 1, CustomerProcessoTeste.class.getName());
        builder = new ProcessBuilder(comando).redirectErrorStream(true).redirectOutput(saida.toFile());
        builder.environment().keySet().removeIf(k -> k.startsWith("CUSTOMER_"));
        builder.environment().put("CUSTOMER_JDBC_URL", postgres.getJdbcUrl()); builder.environment().put("CUSTOMER_DB_USER", postgres.getUsername()); builder.environment().put("CUSTOMER_DB_PASSWORD", postgres.getPassword());
        builder.environment().put("CUSTOMER_HTTP_LOCAL", "true"); builder.environment().put("CUSTOMER_HTTP_PORT", Integer.toString(porta));
        builder.environment().put("CUSTOMER_PUBLIC_KEY_FILE", publica.toString()); builder.environment().put("CUSTOMER_TOKEN_ISSUER", "identity");
        builder.environment().put("CUSTOMER_TOKEN_AUDIENCE", "customer"); builder.environment().put("CUSTOMER_TOKEN_KEY_ID", "chave-1");
        processo = builder.start();
        try {
            assertTrue(processo.waitFor(60, TimeUnit.SECONDS), "Customer não concluiu o encerramento");
            assertEquals(0, processo.exitValue()); assertTrue(Files.readString(saida).contains("API local Customer em 127.0.0.1:" + porta));
        } finally { if (processo.isAlive()) processo.destroyForcibly(); }
    }

    @Test void consultaElegibilidadeExigeTokenEPerfilEValidaRota() throws Exception {
        var db = banco(); var repo = new CustomerRepository(db); var chave = chave();
        var autorizador = new AutorizadorLocal((RSAPublicKey) chave.getPublic(), "identity", "customer", "chave-1", Clock.systemUTC());
        long cliente = repo.cadastrar("Cliente API", "api@exemplo.com", UUID.randomUUID());
        long veiculo = repo.cadastrarVeiculo(cliente, "abc1234");
        String rota = "/interno/v1/clientes/" + cliente + "/veiculos/" + veiculo + "/elegibilidade";
        var http = HttpClient.newHttpClient();
        try (var api = ApiLocalCustomer.iniciar(repo, 0, autorizador)) {
            var autorizado = token(chave, "ATENDENTE", Instant.now());
            assertEquals(401, requisicao(http, api.porta(), rota, null, false).statusCode());
            assertEquals(401, requisicao(http, api.porta(), rota, "Bearer invalido", false).statusCode());
            assertEquals(401, requisicao(http, api.porta(), rota, token(chave(), "GESTOR", Instant.now()), false).statusCode());
            assertEquals(401, requisicao(http, api.porta(), rota, token(chave, "GESTOR", Instant.now().minusSeconds(600)), false).statusCode());
            assertEquals(403, requisicao(http, api.porta(), rota, token(chave, "CLIENTE", Instant.now()), false).statusCode());
            assertEquals(403, requisicao(http, api.porta(), rota, token(chave, "MECANICO", Instant.now()), false).statusCode());
            assertEquals(405, requisicao(http, api.porta(), rota, autorizado, true).statusCode());
            assertEquals(404, requisicao(http, api.porta(), rota + "?extra=1", autorizado, false).statusCode());
            assertEquals(400, requisicao(http, api.porta(), "/interno/v1/clientes/999999999999999999999/veiculos/1/elegibilidade", autorizado, false).statusCode());
            var resposta = requisicao(http, api.porta(), rota, autorizado, false);
            assertEquals(200, resposta.statusCode()); assertTrue(new ObjectMapper().readTree(resposta.body()).get("elegivel").asBoolean());
            repo.alterarStatus(cliente, CustomerRepository.Status.INATIVO, UUID.randomUUID());
            assertFalse(new ObjectMapper().readTree(requisicao(http, api.porta(), rota, token(chave, "GESTOR", Instant.now()), false).body()).get("elegivel").asBoolean());
        }
        assertThrows(IllegalArgumentException.class, () -> ApiLocalCustomer.iniciar(repo, -1, autorizador));
        assertThrows(IllegalArgumentException.class, () -> ApiLocalCustomer.iniciar(repo, 0, autorizador, null, "localhost"));
        try (var api = ApiLocalCustomer.iniciar(repo, 0, autorizador, null, "0.0.0.0")) {
            assertEquals(401, requisicao(http, api.porta(), rota, null, false).statusCode());
            assertEquals(200, requisicao(http, api.porta(), rota, token(chave, "ATENDENTE", Instant.now()), false).statusCode());
        }
    }

    @Test void consultaContatoExigeCredencialDeServicoEProtegeDados() throws Exception {
        var repo = new CustomerRepository(banco()); var par = chave();
        var autorizador = new AutorizadorLocal((RSAPublicKey) par.getPublic(), "identity", "customer", "chave-1", Clock.systemUTC());
        long cliente = repo.cadastrar("Nome privado", "contato@exemplo.com", UUID.randomUUID());
        String caminho = "/interno/v1/clientes/" + cliente + "/contato";
        String segredo = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFG";
        var http = HttpClient.newHttpClient();
        assertThrows(IllegalArgumentException.class, () -> ApiLocalCustomer.iniciar(repo, 0, autorizador, "curto"));
        try (var desabilitada = ApiLocalCustomer.iniciar(repo, 0, autorizador)) {
            assertEquals(404, requisicao(http, desabilitada.porta(), caminho, null, false).statusCode());
        }
        try (var api = ApiLocalCustomer.iniciar(repo, 0, autorizador, segredo)) {
            String base = "http://127.0.0.1:" + api.porta();
            assertEquals(401, requisicao(http, api.porta(), caminho, token(par, "GESTOR", Instant.now()), false).statusCode());
            for (String valor : List.of("errado", segredo + "x")) {
                var req = HttpRequest.newBuilder(URI.create(base + caminho)).header("X-DGCar-Service-Token", valor).GET().build();
                assertEquals(401, http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
            }
            var duplicada = HttpRequest.newBuilder(URI.create(base + caminho)).header("X-DGCar-Service-Token", segredo).header("X-DGCar-Service-Token", segredo).GET().build();
            assertEquals(401, http.send(duplicada, HttpResponse.BodyHandlers.ofString()).statusCode());
            java.util.function.Function<String, HttpRequest> pedido = rota -> HttpRequest.newBuilder(URI.create(base + rota)).header("X-DGCar-Service-Token", segredo).GET().build();
            var resposta = http.send(pedido.apply(caminho), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, resposta.statusCode()); assertEquals("no-store", resposta.headers().firstValue("Cache-Control").orElseThrow());
            var json = new ObjectMapper().readTree(resposta.body()); assertEquals(cliente, json.get("clienteId").asLong()); assertEquals("Nome privado",json.get("nome").asText());assertEquals("contato@exemplo.com", json.get("email").asText()); assertEquals(3, json.size());
            assertThrows(IllegalArgumentException.class, () -> repo.atualizarEmail(cliente, null));
            assertEquals(404, http.send(pedido.apply("/interno/v1/clientes/999999999/contato"), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400, http.send(pedido.apply("/interno/v1/clientes/999999999999999999999/contato"), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404, http.send(pedido.apply(caminho + "?extra=1"), HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }

    @Test void cadastraClienteEVeiculoPelaApiLocalComAutorizacao() throws Exception {
        var db = banco(); var repo = new CustomerRepository(db); var par = chave();
        var auth = new AutorizadorLocal((RSAPublicKey) par.getPublic(), "identity", "customer", "chave-1", Clock.systemUTC());
        var http = HttpClient.newHttpClient();
        try (var api = ApiLocalCustomer.iniciar(repo, 0, auth, null, "127.0.0.1", cep -> java.util.Optional.of(new CustomerRepository.Endereco("Rua teste", "Bairro teste", "Cidade teste", "SP")))) {
            String base = "http://127.0.0.1:" + api.porta();
            String autorizado = token(par, "ATENDENTE", Instant.now());
            java.util.function.BiFunction<String, String, HttpRequest> post = (rota, json) -> HttpRequest.newBuilder(URI.create(base + rota))
                .header("Authorization", autorizado).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
            var semToken = HttpRequest.newBuilder(URI.create(base + "/v1/clientes")).POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertEquals(401, http.send(semToken, HttpResponse.BodyHandlers.ofString()).statusCode());
            var proibido = HttpRequest.newBuilder(URI.create(base + "/v1/clientes")).header("Authorization", token(par, "CLIENTE", Instant.now())).POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertEquals(403, http.send(proibido, HttpResponse.BodyHandlers.ofString()).statusCode());
            var cliente = http.send(post.apply("/v1/clientes", "{\"documento\":\"529.982.247-25\",\"nome\":\"Cliente API\",\"telefone\":\"11999999999\",\"email\":\"cadastro@exemplo.com\",\"cep\":\"12345-678\"}"), HttpResponse.BodyHandlers.ofString());
            assertEquals(201, cliente.statusCode());
            long id = new ObjectMapper().readTree(cliente.body()).get("id").asLong();
            var clienteCriado=new ObjectMapper().readTree(cliente.body());assertEquals("Cliente API",clienteCriado.path("nome").asText());assertEquals("CPF",clienteCriado.path("tipoDocumento").asText());assertEquals("ATIVO",clienteCriado.path("statusCliente").asText());
            assertEquals("cadastro@exemplo.com", repo.consultarContato(id).orElseThrow().email());
            java.util.function.BiFunction<String, String, HttpRequest> getCliente = (rota, credencial) -> HttpRequest.newBuilder(URI.create(base + rota)).header("Authorization", credencial).GET().build();
            var porId = http.send(getCliente.apply("/v1/clientes/" + id, autorizado), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, porId.statusCode()); assertEquals("no-store", porId.headers().firstValue("Cache-Control").orElseThrow());
            var dados = new ObjectMapper().readTree(porId.body()); assertEquals(id,dados.get("id").asLong()); assertEquals("529.982.247-25",dados.get("documento").asText()); assertEquals("ATIVO",dados.get("status").asText());
            var porDocumento = http.send(getCliente.apply("/v1/clientes/documento/52998224725", autorizado), HttpResponse.BodyHandlers.ofString());
            assertEquals(200,porDocumento.statusCode()); assertEquals(id,new ObjectMapper().readTree(porDocumento.body()).get("id").asLong());
            var porCpfFormatado=http.send(getCliente.apply("/v1/clientes/documento/529.982.247-25",autorizado),HttpResponse.BodyHandlers.ofString());assertEquals(200,porCpfFormatado.statusCode());assertEquals(id,new ObjectMapper().readTree(porCpfFormatado.body()).path("id").asLong());
            assertEquals(404,http.send(getCliente.apply("/v1/clientes/999999999",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(getCliente.apply("/v1/clientes/documento/11222333000181",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(getCliente.apply("/v1/clientes/documento/11111111111",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(getCliente.apply("/v1/clientes/999999999999999999999",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(getCliente.apply("/v1/clientes/" + id + "?x=1",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,http.send(getCliente.apply("/v1/clientes/" + id,token(par,"CLIENTE",Instant.now())),HttpResponse.BodyHandlers.ofString()).statusCode());
            long anterior=repo.cadastrar("Cliente anterior","anterior@exemplo.com",UUID.randomUUID());
            var registroAntigo=http.send(getCliente.apply("/v1/clientes/"+anterior,autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,registroAntigo.statusCode()); assertTrue(new ObjectMapper().readTree(registroAntigo.body()).get("documento").isNull());
            String associacao="/v1/clientes/"+anterior+"/documento";
            String cnpj="{\"documento\":\"11.222.333/0001-81\"}";
            assertEquals(409,http.send(post.apply(associacao,"{\"documento\":\"52998224725\"}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(post.apply(associacao,"{\"documento\":\"11111111111\"}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,http.send(post.apply(associacao,cnpj),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,http.send(post.apply(associacao,cnpj),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals("11222333000181",repo.buscarPorId(anterior).orElseThrow().documento());
            var porCnpjFormatado=http.send(getCliente.apply("/v1/clientes/documento/11.222.333%2F0001-81",autorizado),HttpResponse.BodyHandlers.ofString());assertEquals(200,porCnpjFormatado.statusCode());assertEquals(anterior,new ObjectMapper().readTree(porCnpjFormatado.body()).path("id").asLong());
            assertEquals(409,http.send(post.apply(associacao,"{\"documento\":\"52998224725\"}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(post.apply("/v1/clientes/999999999/documento",cnpj),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(post.apply("/v1/clientes/999999999999999999999/documento",cnpj),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(post.apply(associacao+"?x=1",cnpj),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,http.send(post.apply(associacao,"x".repeat(4097)),HttpResponse.BodyHandlers.ofString()).statusCode());
            var associacaoProibida=HttpRequest.newBuilder(URI.create(base+associacao)).header("Authorization",token(par,"CLIENTE",Instant.now())).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(cnpj)).build();
            assertEquals(403,http.send(associacaoProibida,HttpResponse.BodyHandlers.ofString()).statusCode());
            try(var c=db.getConnection();var p=c.prepareStatement("SELECT versao,(SELECT count(*) FROM customer_outbox WHERE cliente_id=?) FROM customer_clientes WHERE id=?")){
                p.setLong(1,anterior);p.setLong(2,anterior);try(var r=p.executeQuery()){assertTrue(r.next());assertEquals(1,r.getLong(1));assertEquals(1,r.getInt(2));}
            }
            var primeira=http.send(getCliente.apply("/v1/clientes?aposId="+(id-1)+"&limite=1",autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,primeira.statusCode()); assertEquals(id,new ObjectMapper().readTree(primeira.body()).get(0).get("id").asLong());
            var proxima=http.send(getCliente.apply("/v1/clientes?limite=1&aposId="+id,autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,proxima.statusCode()); assertEquals(anterior,new ObjectMapper().readTree(proxima.body()).get(0).get("id").asLong());
            var vazia=http.send(getCliente.apply("/v1/clientes?aposId=9223372036854775807",autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,vazia.statusCode()); assertEquals(0,new ObjectMapper().readTree(vazia.body()).size());
            for(String query:List.of("?limite=0","?limite=101","?limite=1&limite=2","?aposId=-1","?x=1","?limite=999999999999"))
                assertEquals(400,http.send(getCliente.apply("/v1/clientes"+query,autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,http.send(getCliente.apply("/v1/clientes",token(par,"CLIENTE",Instant.now())),HttpResponse.BodyHandlers.ofString()).statusCode());
            try (var c = db.getConnection(); var p = c.prepareStatement("SELECT documento,telefone,cep FROM customer_clientes WHERE id=?")) {
                p.setLong(1, id); try (var r = p.executeQuery()) { assertTrue(r.next()); assertEquals("52998224725", r.getString(1)); assertEquals("11999999999", r.getString(2)); assertEquals("12345-678", r.getString(3)); }
            }
            assertEquals(409, http.send(post.apply("/v1/clientes", "{\"documento\":\"52998224725\",\"nome\":\"Outro cliente\",\"email\":\"outro@exemplo.com\"}"), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400, http.send(post.apply("/v1/clientes", "{\"documento\":\"11111111111\",\"nome\":\"Cliente\",\"email\":\"a@b\"}"), HttpResponse.BodyHandlers.ofString()).statusCode());
            java.util.function.BiFunction<String,String,HttpRequest> put = (rota,json) -> HttpRequest.newBuilder(URI.create(base+rota)).header("Authorization",autorizado).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(json)).build();
            String alteracao="{\"nome\":\"Cliente atualizado\",\"telefone\":\"1133334444\",\"email\":\"novo@exemplo.com\"}";
            var atualizado=http.send(put.apply("/v1/clientes/"+id,alteracao),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,atualizado.statusCode()); assertEquals("no-store",atualizado.headers().firstValue("Cache-Control").orElseThrow());
            var dadosAtualizados=new ObjectMapper().readTree(atualizado.body());
            assertEquals("Cliente atualizado",dadosAtualizados.get("nome").asText()); assertEquals("novo@exemplo.com",dadosAtualizados.get("email").asText());
            assertEquals("1133334444",dadosAtualizados.get("telefone").asText()); assertEquals("529.982.247-25",dadosAtualizados.get("documento").asText());
            assertEquals("12345-678",dadosAtualizados.get("cep").asText()); assertEquals("ATIVO",dadosAtualizados.get("status").asText());
            assertEquals("novo@exemplo.com",repo.consultarContato(id).orElseThrow().email());
            assertEquals(404,http.send(put.apply("/v1/clientes/999999999",alteracao),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(put.apply("/v1/clientes/"+id,"{\"nome\":\"A\",\"email\":\"invalido\"}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(put.apply("/v1/clientes/"+id,"{\"nome\":\"Nome\",\"email\":\"a@b\",\"documento\":\"invalido\"}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            var completaCliente=http.send(put.apply("/v1/clientes/"+id,"{\"nome\":\"Cliente atualizado\",\"telefone\":\"1133334444\",\"email\":\"novo@exemplo.com\",\"documento\":\"11111111111\",\"cep\":\"98765-432\"}"),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,completaCliente.statusCode());var clientePreservado=new ObjectMapper().readTree(completaCliente.body());assertEquals("529.982.247-25",clientePreservado.path("documento").asText());assertEquals("12345-678",clientePreservado.path("cep").asText());
            var clienteNoBanco=repo.buscarPorId(id).orElseThrow();assertEquals("52998224725",clienteNoBanco.documento());assertEquals("12345-678",clienteNoBanco.cep());assertEquals("Cliente atualizado",clienteNoBanco.nome());assertEquals("novo@exemplo.com",clienteNoBanco.email());
            assertEquals(404,http.send(put.apply("/v1/clientes/"+id+"?x=1",alteracao),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,http.send(put.apply("/v1/clientes/"+id,"x".repeat(4097)),HttpResponse.BodyHandlers.ofString()).statusCode());
            var putProibido=HttpRequest.newBuilder(URI.create(base+"/v1/clientes/"+id)).header("Authorization",token(par,"CLIENTE",Instant.now())).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(alteracao)).build();
            assertEquals(403,http.send(putProibido,HttpResponse.BodyHandlers.ofString()).statusCode());
            try (var c = db.getConnection(); var p = c.prepareStatement("SELECT count(*) FROM customer_outbox WHERE cliente_id=?")) {
                p.setLong(1, id); try (var r = p.executeQuery()) { assertTrue(r.next()); assertEquals(1, r.getInt(1)); }
            }
            var veiculo = http.send(post.apply("/v1/veiculos", "{\"clienteId\":" + id + ",\"placa\":\"tst-2026\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020}"), HttpResponse.BodyHandlers.ofString());
            assertEquals(201, veiculo.statusCode());
            long veiculoId = new ObjectMapper().readTree(veiculo.body()).get("id").asLong();
            var veiculoCriado=new ObjectMapper().readTree(veiculo.body());assertEquals(id,veiculoCriado.path("clienteId").asLong());assertEquals("Cliente atualizado",veiculoCriado.path("clienteNome").asText());assertEquals("TST2026",veiculoCriado.path("placa").asText());assertEquals(2020,veiculoCriado.path("ano").asInt());
            assertTrue(repo.elegivelParaOs(id, veiculoId));
            String rotaVeiculo="/v1/veiculos/"+veiculoId;
            var consultaVeiculo=http.send(getCliente.apply(rotaVeiculo,autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,consultaVeiculo.statusCode()); assertEquals("no-store",consultaVeiculo.headers().firstValue("Cache-Control").orElseThrow());
            var dadosVeiculo=new ObjectMapper().readTree(consultaVeiculo.body());
            assertEquals(veiculoId,dadosVeiculo.get("id").asLong()); assertEquals(id,dadosVeiculo.get("clienteId").asLong()); assertEquals("TST2026",dadosVeiculo.get("placa").asText());
            assertEquals("Marca",dadosVeiculo.get("marca").asText()); assertEquals("Modelo",dadosVeiculo.get("modelo").asText()); assertEquals(2020,dadosVeiculo.get("ano").asInt());
            long segundoVeiculo=repo.cadastrarVeiculo(id,"TUV1234"); long deOutro=repo.cadastrarVeiculo(anterior,"UVW1234");
            var lista=http.send(getCliente.apply("/v1/veiculos?aposId="+(veiculoId-1)+"&limite=1",autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,lista.statusCode()); assertEquals("no-store",lista.headers().firstValue("Cache-Control").orElseThrow());
            assertEquals(veiculoId,new ObjectMapper().readTree(lista.body()).get(0).get("id").asLong());
            var porCliente=http.send(getCliente.apply("/v1/veiculos/cliente/"+id+"?aposId="+veiculoId+"&limite=10",autorizado),HttpResponse.BodyHandlers.ofString());
            var filtrados=new ObjectMapper().readTree(porCliente.body()); assertEquals(200,porCliente.statusCode());assertEquals(1,filtrados.size());assertEquals(segundoVeiculo,filtrados.get(0).get("id").asLong());
            assertTrue(filtrados.get(0).get("marca").isNull());
            var outro=http.send(getCliente.apply("/v1/veiculos/cliente/"+anterior,autorizado),HttpResponse.BodyHandlers.ofString());
            assertEquals(deOutro,new ObjectMapper().readTree(outro.body()).get(0).get("id").asLong());
            assertEquals(0,new ObjectMapper().readTree(http.send(getCliente.apply("/v1/veiculos/cliente/999999999",autorizado),HttpResponse.BodyHandlers.ofString()).body()).size());
            for(String q:List.of("?limite=0","?limite=101","?aposId=-1","?limite=1&limite=2","?x=1"))
                assertEquals(400,http.send(getCliente.apply("/v1/veiculos"+q,autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(getCliente.apply("/v1/veiculos/cliente/999999999999999999999",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,http.send(getCliente.apply("/v1/veiculos",token(par,"CLIENTE",Instant.now())),HttpResponse.BodyHandlers.ofString()).statusCode());
            String alterarVeiculo="{\"marca\":\"Nova marca\",\"modelo\":\"Novo modelo\",\"ano\":2024}";
            var veiculoAtualizado=http.send(put.apply(rotaVeiculo,alterarVeiculo),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,veiculoAtualizado.statusCode());assertEquals("no-store",veiculoAtualizado.headers().firstValue("Cache-Control").orElseThrow());
            var retornoVeiculo=new ObjectMapper().readTree(veiculoAtualizado.body());
            assertEquals("Nova marca",retornoVeiculo.get("marca").asText());assertEquals("Novo modelo",retornoVeiculo.get("modelo").asText());assertEquals(2024,retornoVeiculo.get("ano").asInt());
            assertEquals(id,retornoVeiculo.get("clienteId").asLong());assertEquals("TST2026",retornoVeiculo.get("placa").asText());
            var completaVeiculo=http.send(put.apply(rotaVeiculo,"{\"placa\":\"ABC1234\",\"clienteId\":999999,\"marca\":\"Nova marca\",\"modelo\":\"Novo modelo\",\"ano\":2024}"),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,completaVeiculo.statusCode());var veiculoPreservado=new ObjectMapper().readTree(completaVeiculo.body());assertEquals("TST2026",veiculoPreservado.path("placa").asText());assertEquals(id,veiculoPreservado.path("clienteId").asLong());
            var veiculoNoBanco=repo.buscarVeiculoPorId(veiculoId).orElseThrow();assertEquals("Nova marca",veiculoNoBanco.marca());assertEquals("Novo modelo",veiculoNoBanco.modelo());assertEquals(2024,veiculoNoBanco.ano());assertEquals("TST2026",veiculoNoBanco.placa());assertEquals(id,veiculoNoBanco.clienteId());
            assertEquals(200,http.send(put.apply("/v1/veiculos/"+segundoVeiculo,alterarVeiculo),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(put.apply("/v1/veiculos/999999999",alterarVeiculo),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(put.apply(rotaVeiculo,"{\"marca\":\"M\",\"modelo\":\"Modelo\",\"ano\":2024}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(put.apply(rotaVeiculo,"{\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2200}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(put.apply(rotaVeiculo,"{\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2024,\"placa\":\"ABC1234\"}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(put.apply(rotaVeiculo+"?x=1",alterarVeiculo),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,http.send(put.apply(rotaVeiculo,"x".repeat(4097)),HttpResponse.BodyHandlers.ofString()).statusCode());
            var veiculoProibido=HttpRequest.newBuilder(URI.create(base+rotaVeiculo)).header("Authorization",token(par,"CLIENTE",Instant.now())).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(alterarVeiculo)).build();
            assertEquals(403,http.send(veiculoProibido,HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(getCliente.apply("/v1/veiculos/999999999",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404,http.send(getCliente.apply(rotaVeiculo+"?x=1",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(getCliente.apply("/v1/veiculos/999999999999999999999",autorizado),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,http.send(getCliente.apply(rotaVeiculo,token(par,"CLIENTE",Instant.now())),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(401,http.send(HttpRequest.newBuilder(URI.create(base+rotaVeiculo)).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            String inativacao="/v1/clientes/"+id+"/inativacao";
            var inativado=http.send(post.apply(inativacao,"{}"),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,inativado.statusCode()); assertTrue(new ObjectMapper().readTree(inativado.body()).get("alterado").asBoolean());
            assertFalse(repo.elegivelParaOs(id,veiculoId)); assertEquals(CustomerRepository.Status.INATIVO,repo.consultarContato(id).orElseThrow().status());
            var repetido=http.send(post.apply(inativacao,"{}"),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,repetido.statusCode()); assertFalse(new ObjectMapper().readTree(repetido.body()).get("alterado").asBoolean());
            try(var c=db.getConnection();var p=c.prepareStatement("SELECT count(*) FROM customer_outbox WHERE cliente_id=? AND status='INATIVO'")) {
                p.setLong(1,id);try(var r=p.executeQuery()){assertTrue(r.next());assertEquals(1,r.getInt(1));}
            }
            assertEquals(404,http.send(post.apply("/v1/clientes/999999999/inativacao","{}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,http.send(post.apply("/v1/clientes/999999999999999999999/inativacao","{}"),HttpResponse.BodyHandlers.ofString()).statusCode());
            var inativacaoProibida=HttpRequest.newBuilder(URI.create(base+inativacao)).header("Authorization",token(par,"CLIENTE",Instant.now())).POST(HttpRequest.BodyPublishers.noBody()).build();
            assertEquals(403,http.send(inativacaoProibida,HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(409, http.send(post.apply("/v1/veiculos", "{\"clienteId\":" + id + ",\"placa\":\"TST2026\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020}"), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404, http.send(post.apply("/v1/veiculos", "{\"clienteId\":999999999,\"placa\":\"XYZ9876\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020}"), HttpResponse.BodyHandlers.ofString()).statusCode());
            for(String json:List.of("{\"clienteId\":"+id+",\"placa\":\"abc\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020}","{\"clienteId\":"+id+",\"placa\":\"ABC1234\",\"marca\":\"M\",\"modelo\":\"Modelo\",\"ano\":2020}","{\"clienteId\":"+id+",\"placa\":\"ABC1234\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":1899}"))
                assertEquals(400,http.send(post.apply("/v1/veiculos",json),HttpResponse.BodyHandlers.ofString()).statusCode());
            for (String json : List.of("{}", "null", "{\"nome\":\"A\",\"email\":\"x@y\",\"extra\":1}", "{\"nome\":\"A\",\"nome\":\"B\"}", "{\"nome\":\"A\"} {}"))
                assertEquals(400, http.send(post.apply("/v1/clientes", json), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400, http.send(post.apply("/v1/veiculos", "{\"placa\":\"ABC1234\"}"), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413, http.send(post.apply("/v1/clientes", "x".repeat(4097)), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(404, http.send(post.apply("/v1/clientes?teste=1", "{}"), HttpResponse.BodyHandlers.ofString()).statusCode());
            var get = HttpRequest.newBuilder(URI.create(base + "/v1/clientes")).header("Authorization", autorizado).GET().build();
            assertEquals(200, http.send(get, HttpResponse.BodyHandlers.ofString()).statusCode());
            var semTipo = HttpRequest.newBuilder(URI.create(base + "/v1/clientes")).header("Authorization", autorizado).POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertEquals(415, http.send(semTipo, HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }

    @Test void publicaEventoEConservaOutboxQuandoNaoHaRota() throws Exception {
        var db = banco();
        try (var c = db.getConnection(); var p = c.prepareStatement("DELETE FROM customer_outbox")) { p.executeUpdate(); }
        var repo = new CustomerRepository(db); var correlacao = UUID.randomUUID();
        long cliente = repo.cadastrar("Cliente evento", "evento@exemplo.com", correlacao);
        var factory = new ConnectionFactory(); factory.setHost(rabbit.getHost()); factory.setPort(rabbit.getMappedPort(5672));
        factory.setUsername("testuser"); factory.setPassword("testpass");
        var publicador = new PublicadorStatus(db, factory);
        assertThrows(IllegalStateException.class, publicador::publicarUm);
        try (var c = db.getConnection(); var p = c.prepareStatement("SELECT publicado_em FROM customer_outbox WHERE cliente_id=?")) {
            p.setLong(1, cliente); try (var r = p.executeQuery()) { assertTrue(r.next()); assertNull(r.getTimestamp(1)); }
        }
        try (var conexao = factory.newConnection(); var canal = conexao.createChannel()) {
            String fila = canal.queueDeclare().getQueue(); canal.queueBind(fila, "dgcar.eventos.v1", "customer.status.v1");
            assertTrue(publicador.publicarUm()); assertFalse(publicador.publicarUm());
            var mensagem = canal.basicGet(fila, true); assertNotNull(mensagem);
            var evento = new ObjectMapper().readTree(mensagem.getBody());
            assertEquals("ClienteStatusAlterado", evento.get("type").asText());
            assertEquals(correlacao.toString(), evento.get("correlationId").asText());
            assertEquals(cliente, evento.get("payload").get("clienteId").asLong());
            assertEquals("ATIVO", evento.get("payload").get("status").asText());
            assertEquals(evento.get("messageId").asText(), mensagem.getProps().getMessageId());
        }
    }
}

class CustomerProcessoTeste {
    public static void main(String[] args) {
        CustomerApplication.main(args);
        System.exit(0);
    }
}
