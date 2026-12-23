package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;
import br.com.dgcar.customer.security.AutorizadorLocal;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

class ConsultaDocumentoHttpTest {
 @Test void aceitaDocumentoFormatadoERejeitaEntradaInvalida()throws Exception{
  var gerador=KeyPairGenerator.getInstance("RSA");gerador.initialize(2048);var par=gerador.generateKeyPair();var agora=Instant.now();
  var claims=new JWTClaimsSet.Builder().issuer("identity").audience("customer").subject(UUID.randomUUID().toString()).claim("perfil","GESTOR").issueTime(Date.from(agora)).notBeforeTime(Date.from(agora)).expirationTime(Date.from(agora.plusSeconds(300))).jwtID(UUID.randomUUID().toString()).build();
  var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID("chave-1").build(),claims);jwt.sign(new RSASSASigner(par.getPrivate()));
  var auth=new AutorizadorLocal((RSAPublicKey)par.getPublic(),"identity","customer","chave-1",Clock.systemUTC());
  var estado=new java.util.concurrent.atomic.AtomicReference<String>();
  var db=new PGSimpleDataSource(){@Override public java.sql.Connection getConnection()throws SQLException{throw new SQLException("Falha simulada",estado.get());}};
  try(var api=ApiLocalCustomer.iniciar(new CustomerRepository(db),0,auth,null,"127.0.0.1",cep->java.util.Optional.empty(),null,null,null,id->false)){
   var http=HttpClient.newHttpClient();String base="http://127.0.0.1:"+api.porta()+"/v1/clientes/documento/",token="Bearer "+jwt.serialize();
   assertEquals(503,get(http,base+"52998224725",token));assertEquals(503,get(http,base+"529.982.247-25",token));assertEquals(503,get(http,base+"11.222.333%2F0001-81",token));
   assertEquals(400,get(http,base+"111.111.111-11",token));assertEquals(404,get(http,base+"529%2098224725",token));assertEquals(401,get(http,base+"529.982.247-25",null));
   String veiculo="http://127.0.0.1:"+api.porta()+"/v1/veiculos/42";assertEquals(401,excluir(http,veiculo,null));assertEquals(503,excluir(http,veiculo,token));assertEquals(404,excluir(http,veiculo+"?x=1",token));
   String placa="http://127.0.0.1:"+api.porta()+"/v1/veiculos/placa/";assertEquals(401,get(http,placa+"ABC1234",null));assertEquals(503,get(http,placa+"abc-1d23",token));assertEquals(400,get(http,placa+"invalida",token));assertEquals(404,get(http,placa+"ABC1234?x=1",token));
   String cliente="http://127.0.0.1:"+api.porta()+"/v1/clientes/42";assertEquals(401,excluir(http,cliente,null));assertEquals(503,excluir(http,cliente,token));assertEquals(404,excluir(http,cliente+"?x=1",token));
   assertEquals(503,atualizar(http,cliente,token,"{\"documento\":\"529.982.247-25\",\"nome\":\"Cliente\",\"telefone\":\"123\",\"email\":\"a@example.invalid\",\"cep\":\"12345-678\"}"));
   assertEquals(400,atualizar(http,cliente,token,"{\"documento\":\"invalido\",\"nome\":\"Cliente\",\"email\":\"a@example.invalid\"}"));
   assertEquals(503,atualizar(http,veiculo,token,"{\"placa\":\"ABC1234\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020,\"clienteId\":42}"));
   assertEquals(400,atualizar(http,veiculo,token,"{\"placa\":\"invalida\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020,\"clienteId\":42}"));
   String cadastroVeiculo="{\"clienteId\":42,\"placa\":\"ABC1234\",\"marca\":\"Marca\",\"modelo\":\"Modelo\",\"ano\":2020}";String listaVeiculos="http://127.0.0.1:"+api.porta()+"/v1/veiculos";
   estado.set("23503");assertEquals(404,cadastrar(http,listaVeiculos,token,cadastroVeiculo));estado.set("23505");assertEquals(409,cadastrar(http,listaVeiculos,token,cadastroVeiculo));estado.set("08001");assertEquals(503,cadastrar(http,listaVeiculos,token,cadastroVeiculo));
   String cadastroCliente="http://127.0.0.1:"+api.porta()+"/v1/clientes";
   assertEquals(503,cadastrar(http,cadastroCliente,token,"{\"documento\":\"52998224725\",\"nome\":\"Cliente\",\"email\":\"cliente@example.invalid\",\"cep\":\"01310100\",\"logradouro\":\"Rua A\",\"cidade\":\"Cidade\",\"uf\":\"sp\"}"));
   assertEquals(400,cadastrar(http,cadastroCliente,token,"{\"documento\":\"52998224725\",\"nome\":\"Cliente\",\"email\":\"cliente@example.invalid\",\"uf\":\"XYZ\"}"));
  }
 }
 private static int get(HttpClient http,String url,String token)throws Exception{var req=HttpRequest.newBuilder(URI.create(url));if(token!=null)req.header("Authorization",token);return http.send(req.GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode();}
 private static int excluir(HttpClient http,String url,String token)throws Exception{var req=HttpRequest.newBuilder(URI.create(url));if(token!=null)req.header("Authorization",token);return http.send(req.DELETE().build(),HttpResponse.BodyHandlers.discarding()).statusCode();}
 private static int atualizar(HttpClient http,String url,String token,String corpo)throws Exception{return http.send(HttpRequest.newBuilder(URI.create(url)).header("Authorization",token).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(corpo)).build(),HttpResponse.BodyHandlers.discarding()).statusCode();}
 private static int cadastrar(HttpClient http,String url,String token,String corpo)throws Exception{return http.send(HttpRequest.newBuilder(URI.create(url)).header("Authorization",token).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(corpo)).build(),HttpResponse.BodyHandlers.discarding()).statusCode();}
}
