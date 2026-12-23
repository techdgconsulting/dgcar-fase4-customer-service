package br.com.dgcar.customer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers class ConsultaDadosOsTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @Test void exigeCredencialEspecificaERetornaSomenteParVinculado()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());Flyway.configure().dataSource(db).load().migrate();var repo=new CustomerRepository(db);
  long cliente=repo.cadastrarCompleto("12345678909","Cliente Teste",null,"teste@example.invalid",null,UUID.randomUUID());long outro=repo.cadastrar("Outro","outro@example.invalid",UUID.randomUUID());long veiculo=repo.cadastrarVeiculoCompleto(cliente,"ABC1234","Marca","Modelo",2020);
  var g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);var auth=new br.com.dgcar.customer.security.AutorizadorLocal((RSAPublicKey)g.generateKeyPair().getPublic(),"identity","customer","kid",Clock.systemUTC());String segredo="consulta_os_credencial_teste_123456789";
  try(var api=ApiLocalCustomer.iniciar(repo,0,auth,null,"127.0.0.1",x->java.util.Optional.empty(),null,null,null,null,segredo)){
   String base="http://127.0.0.1:"+api.porta()+"/interno/v1/clientes/";var http=HttpClient.newHttpClient();String path=base+cliente+"/veiculos/"+veiculo+"/dados-os";
   assertEquals(401,enviar(http,path,null).statusCode());assertEquals(401,enviar(http,path,"credencial_invalida_123456789012345").statusCode());assertEquals(404,enviar(http,base+outro+"/veiculos/"+veiculo+"/dados-os",segredo).statusCode());
   var resposta=enviar(http,path,segredo);assertEquals(200,resposta.statusCode());var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(resposta.body());assertEquals("Cliente Teste",json.path("clienteNome").asText());assertEquals("123.456.789-09",json.path("clienteDocumento").asText());assertEquals("ABC1234",json.path("veiculoPlaca").asText());assertEquals(2020,json.path("ano").asInt());assertFalse(json.has("email"));
  }
 }
 private static HttpResponse<String> enviar(HttpClient http,String url,String token)throws Exception{var b=HttpRequest.newBuilder(URI.create(url)).GET();if(token!=null)b.header("X-DGCar-Service-Token",token);return http.send(b.build(),HttpResponse.BodyHandlers.ofString());}
}
