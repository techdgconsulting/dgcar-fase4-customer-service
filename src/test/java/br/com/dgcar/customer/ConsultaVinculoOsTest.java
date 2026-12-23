package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ConsultaVinculoOsTest {
 @Test void consultaVinculoERecusaRespostasInvalidas()throws Exception{
  String token="v".repeat(40);var status=new AtomicInteger(200);var corpo=new AtomicReference<>("{\"possuiOrdens\":true}");
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/interno/v1/vinculos/veiculos/42/ordens",e->{try(e){assertEquals(token,e.getRequestHeaders().getFirst("X-DGCar-Service-Token"));byte[] bytes=corpo.get().getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(status.get(),bytes.length);e.getResponseBody().write(bytes);}});server.start();
  try{var cliente=new ConsultaVinculoOs("http://127.0.0.1:"+server.getAddress().getPort(),token);assertTrue(cliente.possuiOrdens(42));corpo.set("{\"possuiOrdens\":false}");assertFalse(cliente.possuiOrdens(42));corpo.set("{\"possuiOrdens\":false,\"extra\":true}");assertThrows(java.io.IOException.class,()->cliente.possuiOrdens(42));status.set(503);assertThrows(java.io.IOException.class,()->cliente.possuiOrdens(42));assertThrows(IllegalArgumentException.class,()->cliente.possuiOrdens(0));}finally{server.stop(0);}
 }
 @Test void consultaVinculoClienteNoContratoProprio()throws Exception{
  String token="t".repeat(40);var servidor=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  servidor.createContext("/interno/v1/vinculos/clientes/17/ordens",e->{try(e){assertEquals(token,e.getRequestHeaders().getFirst("X-DGCar-Service-Token"));byte[] b="{\"possuiOrdens\":true}".getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,b.length);e.getResponseBody().write(b);}});servidor.start();
  try{var consulta=new ConsultaVinculoOs("http://127.0.0.1:"+servidor.getAddress().getPort(),token);assertTrue(consulta.possuiOrdensCliente(17));assertThrows(IllegalArgumentException.class,()->consulta.possuiOrdensCliente(0));}finally{servidor.stop(0);}
 }
}
