package br.com.dgcar.customer;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class EnderecoClienteTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @Test void enderecoInformadoTemPrioridadeSobreViaCep(){
  var consulta=new java.util.concurrent.atomic.AtomicInteger();
  java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> viaCep=cep->{consulta.incrementAndGet();return java.util.Optional.of(new CustomerRepository.Endereco("ViaCEP",null,null,"SP"));};
  var manual=new CadastroLocal.Cliente("52998224725","Cliente",null,"c@example.invalid","01310100","Rua informada",null,"Cidade","sp");
  var endereco=CadastroLocal.enderecoParaCadastro(manual,viaCep).orElseThrow();assertEquals("Rua informada",endereco.logradouro());assertEquals("sp",endereco.uf());assertEquals(0,consulta.get());assertEquals("01310100",CadastroLocal.cepParaCadastro(manual.cep(),java.util.Optional.of(endereco)));
  var semManual=new CadastroLocal.Cliente("52998224725","Cliente",null,"c@example.invalid","01310100"," ",null,null,null);
  assertEquals("ViaCEP",CadastroLocal.enderecoParaCadastro(semManual,viaCep).orElseThrow().logradouro());assertEquals(1,consulta.get());
  var semCep=new CadastroLocal.Cliente("52998224725","Cliente",null,"c@example.invalid",null,null,null,null,null);assertTrue(CadastroLocal.enderecoParaCadastro(semCep,viaCep).isEmpty());assertEquals(1,consulta.get());
 }
 @Test void cadastroSoGuardaCepQuandoConsultaRetornaEndereco(){
  var endereco=new CustomerRepository.Endereco("Rua","Bairro","Cidade","SP");
  assertNull(CadastroLocal.cepParaCadastro("01310100",java.util.Optional.empty()));
  assertEquals("01310100",CadastroLocal.cepParaCadastro("01310100",java.util.Optional.of(endereco)));
  assertNull(CadastroLocal.cepParaCadastro(null,java.util.Optional.empty()));
 }
 @Test void consultaViaCepValidaRespostaETrataIndisponibilidade()throws Exception{
  var resposta=new AtomicReference<>("{\"cep\":\"01310-100\",\"logradouro\":\"Avenida Paulista\",\"bairro\":\"Bela Vista\",\"localidade\":\"São Paulo\",\"uf\":\"SP\"}");
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/ws/01310100/json/",e->{byte[] b=resposta.get().getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,b.length);try(var o=e.getResponseBody()){o.write(b);}});server.start();
  try{var consulta=new ConsultaViaCep("http://127.0.0.1:"+server.getAddress().getPort()+"/ws/");
   assertEquals("São Paulo",consulta.buscar("01310-100").orElseThrow().cidade());
   assertTrue(consulta.buscar("incorreto").isEmpty());resposta.set("{\"erro\":true}");assertTrue(consulta.buscar("01310100").isEmpty());
   resposta.set("{\"cep\":\"99999-999\",\"uf\":\"SP\"}");assertTrue(consulta.buscar("01310100").isEmpty());
   resposta.set("{\"cep\":\"01310-100\",\"uf\":\"INVALIDA\"}");assertTrue(consulta.buscar("01310100").isEmpty());
  }finally{server.stop(0);}
 }
 @Test void migrationEArmazenamentoDoEndereco()throws Exception{
  String schema="teste_"+UUID.randomUUID().toString().replace("-","");var admin=fonte(null);
  try(var c=admin.getConnection();var q=c.createStatement()){q.execute("CREATE SCHEMA "+schema);}
  try{
   var db=fonte(schema);Flyway.configure().dataSource(db).schemas(schema).defaultSchema(schema).target("5").load().migrate();
   try(var c=db.getConnection();var q=c.createStatement()){q.execute("INSERT INTO customer_clientes(nome,email,status,versao) VALUES ('Anterior','anterior@example.invalid','ATIVO',1)");}
   Flyway.configure().dataSource(db).schemas(schema).defaultSchema(schema).load().migrate();
   var repo=new CustomerRepository(db);assertNull(repo.buscarPorId(1).orElseThrow().logradouro());
   var endereco=new CustomerRepository.Endereco("Avenida Paulista","Bela Vista","São Paulo","SP");
   long id=repo.cadastrarCompleto("52998224725","Cliente Teste","11999999999","teste@example.invalid","01310-100",endereco,UUID.randomUUID());
   var cliente=repo.buscarPorId(id).orElseThrow();assertEquals("Avenida Paulista",cliente.logradouro());assertEquals("SP",cliente.uf());
   assertEquals("São Paulo",repo.atualizarCliente(id,"Nome Atualizado",null,"novo@example.invalid").orElseThrow().cidade());
   assertEquals("Bela Vista",repo.listarClientes(0,100).get(1).bairro());
   long sem=repo.cadastrarCompleto("11144477735","Outro Cliente",null,"outro@example.invalid","01310100",UUID.randomUUID());assertNull(repo.buscarPorId(sem).orElseThrow().cidade());
   var gerador=java.security.KeyPairGenerator.getInstance("RSA");gerador.initialize(2048);var chaves=gerador.generateKeyPair();var agora=java.time.Instant.now();
   var claims=new com.nimbusds.jwt.JWTClaimsSet.Builder().issuer("identity").audience("customer").subject(UUID.randomUUID().toString()).claim("perfil","GESTOR").issueTime(java.util.Date.from(agora)).notBeforeTime(java.util.Date.from(agora)).expirationTime(java.util.Date.from(agora.plusSeconds(300))).jwtID(UUID.randomUUID().toString()).build();
   var jwt=new com.nimbusds.jwt.SignedJWT(new com.nimbusds.jose.JWSHeader.Builder(com.nimbusds.jose.JWSAlgorithm.RS256).type(new com.nimbusds.jose.JOSEObjectType("at+jwt")).keyID("chave-1").build(),claims);jwt.sign(new com.nimbusds.jose.crypto.RSASSASigner(chaves.getPrivate()));
   var auth=new br.com.dgcar.customer.security.AutorizadorLocal((java.security.interfaces.RSAPublicKey)chaves.getPublic(),"identity","customer","chave-1",java.time.Clock.systemUTC());
   var chamadas=new java.util.concurrent.atomic.AtomicInteger();var retorno=new AtomicReference<>(java.util.Optional.of(endereco));
   try(var api=ApiLocalCustomer.iniciar(repo,0,auth,null,"127.0.0.1",cep->{chamadas.incrementAndGet();return retorno.get();})){
    var http=java.net.http.HttpClient.newHttpClient();String base="http://127.0.0.1:"+api.porta();
    for(String corpo:java.util.List.of("{\"documento\":\"invalido\",\"nome\":\"Cliente API\",\"email\":\"api@example.invalid\",\"cep\":\"01310100\"}","{\"documento\":\"93541134780\",\"nome\":\"A\",\"email\":\"api@example.invalid\",\"cep\":\"01310100\"}","{\"documento\":\"93541134780\",\"nome\":\"Cliente API\",\"email\":\"invalido\",\"cep\":\"01310100\"}","{\"documento\":\"93541134780\",\"nome\":\"Cliente API\",\"email\":\"api@example.invalid\",\"cep\":\"123\"}")){
     var invalida=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/v1/clientes")).header("Authorization","Bearer "+jwt.serialize()).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(corpo)).build();assertEquals(400,http.send(invalida,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals(0,chamadas.get());
    }
    var req=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/v1/clientes")).header("Authorization","Bearer "+jwt.serialize()).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"documento\":\"93541134780\",\"nome\":\"Cliente API\",\"email\":\"api@example.invalid\",\"cep\":\"01310100\"}")).build();
    var resp=http.send(req,java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(201,resp.statusCode());assertEquals(1,chamadas.get());long idApi=new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp.body()).path("id").longValue();assertEquals("SP",repo.buscarPorId(idApi).orElseThrow().uf());
    retorno.set(java.util.Optional.empty());
    var semEndereco=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/v1/clientes")).header("Authorization","Bearer "+jwt.serialize()).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"documento\":\"11222333000181\",\"nome\":\"Cliente sem endereco\",\"email\":\"sem@example.invalid\",\"cep\":\"01310100\"}")).build();
    var respostaSem=http.send(semEndereco,java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(201,respostaSem.statusCode());var jsonSem=new com.fasterxml.jackson.databind.ObjectMapper().readTree(respostaSem.body());assertTrue(jsonSem.path("cep").isNull());assertNull(repo.buscarPorId(jsonSem.path("id").longValue()).orElseThrow().cep());
    retorno.set(java.util.Optional.of(endereco));
    String atualizacao=base+"/v1/clientes/"+idApi+"/endereco/atualizacao";
    var semToken=java.net.http.HttpRequest.newBuilder(java.net.URI.create(atualizacao)).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();assertEquals(401,http.send(semToken,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
    var vazio=java.net.http.HttpRequest.newBuilder(java.net.URI.create(atualizacao.replace("/"+idApi+"/","/1/"))).header("Authorization","Bearer "+jwt.serialize()).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();assertEquals(409,http.send(vazio,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals(2,chamadas.get());
    var atualizar=java.net.http.HttpRequest.newBuilder(java.net.URI.create(atualizacao)).header("Authorization","Bearer "+jwt.serialize()).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
    retorno.set(java.util.Optional.empty());assertEquals(503,http.send(atualizar,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals("São Paulo",repo.buscarPorId(idApi).orElseThrow().cidade());
    retorno.set(java.util.Optional.of(new CustomerRepository.Endereco("Rua Nova","Centro","Cidade Nova","SP")));assertEquals(200,http.send(atualizar,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals("Cidade Nova",repo.buscarPorId(idApi).orElseThrow().cidade());
    assertFalse(repo.atualizarEndereco(idApi,"99999999",endereco));assertEquals("Cidade Nova",repo.buscarPorId(idApi).orElseThrow().cidade());
    var corpoExtra=java.net.http.HttpRequest.newBuilder(java.net.URI.create(atualizacao)).header("Authorization","Bearer "+jwt.serialize()).POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}" )).build();assertEquals(400,http.send(corpoExtra,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
    String lote=base+"/v1/clientes/enderecos/reprocessamento?aposId="+(sem-1)+"&limite=1";
    var reprocessar=java.net.http.HttpRequest.newBuilder(java.net.URI.create(lote)).header("Authorization","Bearer "+jwt.serialize()).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
    retorno.set(java.util.Optional.empty());var falhaLote=new com.fasterxml.jackson.databind.ObjectMapper().readTree(http.send(reprocessar,java.net.http.HttpResponse.BodyHandlers.ofString()).body());assertEquals("NAO_OBTIDO",falhaLote.path("resultados").get(0).path("resultado").asText());assertTrue(falhaLote.path("haMais").asBoolean());assertEquals(sem,falhaLote.path("proximoAposId").asLong());assertNull(repo.buscarPorId(sem).orElseThrow().cidade());
    retorno.set(java.util.Optional.of(endereco));var sucessoLote=new com.fasterxml.jackson.databind.ObjectMapper().readTree(http.send(reprocessar,java.net.http.HttpResponse.BodyHandlers.ofString()).body());assertEquals("ATUALIZADO",sucessoLote.path("resultados").get(0).path("resultado").asText());assertEquals("São Paulo",repo.buscarPorId(sem).orElseThrow().cidade());
    var repetido=new com.fasterxml.jackson.databind.ObjectMapper().readTree(http.send(reprocessar,java.net.http.HttpResponse.BodyHandlers.ofString()).body());assertEquals("JA_PREENCHIDO",repetido.path("resultados").get(0).path("resultado").asText());assertFalse(repo.preencherEnderecoAusente(idApi,"01310100",endereco));assertEquals("Cidade Nova",repo.buscarPorId(idApi).orElseThrow().cidade());
    int antesManual=chamadas.get();var manual=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/v1/clientes")).header("Authorization","Bearer "+jwt.serialize()).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"documento\":\"12345678909\",\"nome\":\"Cliente Manual\",\"email\":\"manual@example.invalid\",\"cep\":\"01310100\",\"logradouro\":\"Rua informada\",\"cidade\":\"Cidade\",\"uf\":\"sp\"}")).build();
    var respostaManual=http.send(manual,java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(201,respostaManual.statusCode());assertEquals(antesManual,chamadas.get());long idManual=new com.fasterxml.jackson.databind.ObjectMapper().readTree(respostaManual.body()).path("id").longValue();var salvo=repo.buscarPorId(idManual).orElseThrow();assertEquals("Rua informada",salvo.logradouro());assertEquals("01310100",salvo.cep());assertEquals("sp",salvo.uf());
    var invalido=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/v1/clientes/enderecos/reprocessamento?limite=21")).header("Authorization","Bearer "+jwt.serialize()).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();assertEquals(400,http.send(invalido,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
   }
  }finally{try(var c=admin.getConnection();var q=c.createStatement()){q.execute("DROP SCHEMA "+schema+" CASCADE");}}
 }
 private static PGSimpleDataSource fonte(String schema){var d=new PGSimpleDataSource();d.setURL(postgres.getJdbcUrl());d.setCurrentSchema(schema==null?"public":schema);d.setUser(postgres.getUsername());d.setPassword(postgres.getPassword());return d;}
}
