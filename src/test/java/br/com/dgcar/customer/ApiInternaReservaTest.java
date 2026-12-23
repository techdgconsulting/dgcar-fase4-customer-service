package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class ApiInternaReservaTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");

 @Test void reservaConfirmacaoCancelamentoEConsultaPendentesPorHttp()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());Flyway.configure().dataSource(db).load().migrate();
  var cadastro=new CustomerRepository(db);long cliente=cadastro.cadastrar("Cliente API","cliente@example.invalid",UUID.randomUUID());long veiculo=cadastro.cadastrarVeiculo(cliente,"ABC1234");
  String segredo="segredo-reserva-abcdefghijklmnopqrstuvwxyz",cancelamento="segredo-cancelamento-zyxwvutsrqponmlkjihgfedcba";
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/interno/v1/reservas-abertura/",e->ApiInternaReserva.tratar(e,new ReservaAberturaOsRepository(db),segredo,cancelamento));server.start();
  try{
   var http=HttpClient.newHttpClient();String base="http://127.0.0.1:"+server.getAddress().getPort()+"/interno/v1/reservas-abertura/";UUID reserva=UUID.randomUUID(),os=UUID.randomUUID();String corpo="{\"clienteId\":"+cliente+",\"veiculoId\":"+veiculo+"}";
   var criada=enviar(http,base+reserva,"PUT",segredo,corpo);assertEquals(200,criada.statusCode());assertTrue(criada.body().contains("PENDENTE"));assertEquals(200,enviar(http,base+reserva,"GET",segredo,null).statusCode());
   var pendentes=enviar(http,base+"pendentes","GET",segredo,null);assertEquals(200,pendentes.statusCode());assertTrue(pendentes.body().contains(reserva.toString()));
   var depois=enviar(http,base+"pendentes?apos="+UUID.randomUUID(),"GET",segredo,null);assertEquals(200,depois.statusCode());assertTrue(depois.body().contains("\"haMais\":false"));
   assertEquals(200,enviar(http,base+reserva+"/confirmacao","POST",segredo,"{\"osId\":\""+os+"\"}").statusCode());assertTrue(enviar(http,base+reserva,"GET",segredo,null).body().contains("CONFIRMADA"));
   assertEquals(409,enviar(http,base+reserva+"/confirmacao","POST",segredo,"{\"osId\":\""+UUID.randomUUID()+"\"}").statusCode());
   UUID cancelar=UUID.randomUUID();assertEquals(200,enviar(http,base+cancelar,"PUT",segredo,corpo).statusCode());assertEquals(200,enviar(http,base+cancelar+"/cancelamento","POST",cancelamento,corpo).statusCode());assertEquals(200,enviar(http,base+cancelar+"/cancelamento","POST",cancelamento,corpo).statusCode());assertTrue(enviar(http,base+cancelar,"GET",segredo,null).body().contains("CANCELADA"));
   assertEquals(422,enviar(http,base+UUID.randomUUID(),"PUT",segredo,"{\"clienteId\":"+cliente+",\"veiculoId\":99999}").statusCode());
  }finally{server.stop(0);}
 }

 @Test void autenticaValidaEntradaETrataBancoIndisponivel() throws Exception {
  String segredo="abcdefghijklmnopqrstuvwxyz0123456789";
  var db=new PGSimpleDataSource(){@Override public Connection getConnection() throws SQLException{throw new SQLException("indisponivel");}};
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  String cancelamento="zyxwvutsrqponmlkjihgfedcba9876543210";
  server.createContext("/interno/v1/reservas-abertura/",e->ApiInternaReserva.tratar(e,new ReservaAberturaOsRepository(db),segredo,cancelamento));server.start();
  try{
   var http=HttpClient.newHttpClient();String url="http://127.0.0.1:"+server.getAddress().getPort()+"/interno/v1/reservas-abertura/"+UUID.randomUUID();
   assertEquals(401,enviar(http,url,"GET",null,null).statusCode());
   assertEquals(401,enviar(http,url,"GET","incorreto",null).statusCode());
   assertEquals(503,enviar(http,url,"GET",segredo,null).statusCode());
   assertEquals(405,enviar(http,url,"DELETE",segredo,null).statusCode());
   assertEquals(400,enviar(http,url,"PUT",segredo,"{\"clienteId\":1,\"clienteId\":2,\"veiculoId\":3}").statusCode());
   assertEquals(400,enviar(http,url,"PUT",segredo,"{\"clienteId\":0,\"veiculoId\":3}").statusCode());
   assertEquals(503,enviar(http,url,"PUT",segredo,"{\"clienteId\":1,\"veiculoId\":3}").statusCode());
   assertEquals(400,enviar(http,url+"/confirmacao","POST",segredo,"{\"osId\":\"invalido\"}").statusCode());
   assertEquals(503,enviar(http,url+"/confirmacao","POST",segredo,"{\"osId\":\""+UUID.randomUUID()+"\"}").statusCode());
   assertEquals(401,enviar(http,url+"/cancelamento","POST",segredo,"{\"clienteId\":1,\"veiculoId\":3}").statusCode());assertEquals(400,enviar(http,url+"/cancelamento","POST",cancelamento,"{\"clienteId\":0,\"veiculoId\":3}").statusCode());assertEquals(503,enviar(http,url+"/cancelamento","POST",cancelamento,"{\"clienteId\":1,\"veiculoId\":3}").statusCode());
   assertEquals(404,enviar(http,url+"?x=1","GET",segredo,null).statusCode());
   String pendentes="http://127.0.0.1:"+server.getAddress().getPort()+"/interno/v1/reservas-abertura/pendentes";
   assertEquals(401,enviar(http,pendentes,"GET",null,null).statusCode());assertEquals(405,enviar(http,pendentes,"POST",segredo,"{}").statusCode());assertEquals(400,enviar(http,pendentes+"?apos=incorreto","GET",segredo,null).statusCode());assertEquals(503,enviar(http,pendentes,"GET",segredo,null).statusCode());
  }finally{server.stop(0);}
 }
 private static HttpResponse<String> enviar(HttpClient http,String url,String metodo,String token,String corpo)throws Exception{
  var req=HttpRequest.newBuilder(URI.create(url));if(token!=null)req.header("X-DGCar-Service-Token",token);if(corpo!=null)req.header("Content-Type","application/json");
  return http.send(req.method(metodo,corpo==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(corpo)).build(),HttpResponse.BodyHandlers.ofString());
 }
}
