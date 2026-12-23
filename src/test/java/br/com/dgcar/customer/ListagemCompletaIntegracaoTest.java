package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;
import br.com.dgcar.customer.security.AutorizadorLocal;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers class ListagemCompletaIntegracaoTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @Test void listasSemFiltroDePaginacaoRetornamTodosOsRegistros()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());org.flywaydb.core.Flyway.configure().dataSource(db).load().migrate();
  try(var c=db.getConnection();var s=c.createStatement()){
   s.execute("INSERT INTO customer_clientes(nome,email,status,versao) SELECT 'Cliente '||i,'cliente'||i||'@example.invalid','ATIVO',1 FROM generate_series(1,105) i");
   s.execute("INSERT INTO customer_veiculos(cliente_id,placa) SELECT 1,'AA'||lpad(i::text,5,'0') FROM generate_series(1,105) i");
   s.execute("INSERT INTO customer_veiculos(cliente_id,placa) VALUES (2,'BB00001')");
  }
  var g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);var par=g.generateKeyPair();var auth=new AutorizadorLocal((RSAPublicKey)par.getPublic(),"identity","customer","kid",Clock.systemUTC());var agora=Instant.now();var claims=new JWTClaimsSet.Builder().issuer("identity").audience("customer").subject(UUID.randomUUID().toString()).jwtID(UUID.randomUUID().toString()).issueTime(Date.from(agora)).notBeforeTime(Date.from(agora)).expirationTime(Date.from(agora.plusSeconds(300))).claim("perfil","ATENDENTE").build();var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID("kid").build(),claims);jwt.sign(new RSASSASigner(par.getPrivate()));String token="Bearer "+jwt.serialize();var http=HttpClient.newHttpClient();var json=new ObjectMapper();
  try(var api=ApiLocalCustomer.iniciar(new CustomerRepository(db),0,auth)){
   String base="http://127.0.0.1:"+api.porta();assertEquals(105,json.readTree(get(http,base+"/v1/clientes",token).body()).size());assertEquals(106,json.readTree(get(http,base+"/v1/veiculos",token).body()).size());assertEquals(105,json.readTree(get(http,base+"/v1/veiculos/cliente/1",token).body()).size());
   var clientes=json.readTree(get(http,base+"/v1/clientes?limite=50",token).body());assertEquals(50,clientes.size());long cursor=clientes.get(49).path("id").asLong();assertEquals(55,json.readTree(get(http,base+"/v1/clientes?aposId="+cursor+"&limite=100",token).body()).size());
   var veiculos=json.readTree(get(http,base+"/v1/veiculos/cliente/1?limite=50",token).body());assertEquals(50,veiculos.size());cursor=veiculos.get(49).path("id").asLong();assertEquals(55,json.readTree(get(http,base+"/v1/veiculos/cliente/1?aposId="+cursor+"&limite=100",token).body()).size());
   assertEquals(401,get(http,base+"/v1/clientes",null).statusCode());
  }
 }
 private static HttpResponse<String> get(HttpClient http,String url,String token)throws Exception{var b=HttpRequest.newBuilder(URI.create(url));if(token!=null)b.header("Authorization",token);return http.send(b.GET().build(),HttpResponse.BodyHandlers.ofString());}
}
