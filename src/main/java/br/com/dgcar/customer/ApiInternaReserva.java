package br.com.dgcar.customer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.UUID;
import java.util.regex.Pattern;

/** Interface interna preparatória para abertura de ordens. */
final class ApiInternaReserva {
 private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 private static final Pattern CAMINHO=Pattern.compile("^/interno/v1/reservas-abertura/([0-9a-f-]{36})(/confirmacao|/cancelamento)?$");
 private ApiInternaReserva(){}
 static void tratar(HttpExchange e,ReservaAberturaOsRepository repo,String segredo)throws IOException{
  tratar(e,repo,segredo,null);
 }
 static void tratar(HttpExchange e,ReservaAberturaOsRepository repo,String segredo,String segredoCancelamento)throws IOException{
  try(e){
   boolean cancelamento=e.getRequestURI().getRawPath().endsWith("/cancelamento");String credencialEsperada=cancelamento?segredoCancelamento:segredo;
   if(credencialEsperada==null){responder(e,404,"{}");return;}
   var credenciais=e.getRequestHeaders().get("X-DGCar-Service-Token");
   if(credenciais==null||credenciais.size()!=1||!MessageDigest.isEqual(credencialEsperada.getBytes(StandardCharsets.UTF_8),credenciais.get(0).getBytes(StandardCharsets.UTF_8))){responder(e,401,"{}");return;}
   if("/interno/v1/reservas-abertura/pendentes".equals(e.getRequestURI().getRawPath())){listarPendentes(e,repo);return;}
   var caminho=CAMINHO.matcher(e.getRequestURI().getRawPath());
   if(!caminho.matches()||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
   UUID requisicao;
   try{requisicao=UUID.fromString(caminho.group(1));if(!requisicao.toString().equals(caminho.group(1)))throw new IllegalArgumentException();}catch(IllegalArgumentException ex){responder(e,400,"{}");return;}
   boolean confirmacao="/confirmacao".equals(caminho.group(2));
   String metodo=e.getRequestMethod();
   if(!(confirmacao||cancelamento?"POST".equals(metodo):"PUT".equals(metodo)||"GET".equals(metodo))){e.getResponseHeaders().set("Allow",confirmacao||cancelamento?"POST":"GET, PUT");responder(e,405,"{}");return;}
   try{
    ReservaAberturaOsRepository.Reserva resultado;
    if("GET".equals(metodo)){resultado=repo.consultar(requisicao);}
    else{
     String tipo=e.getRequestHeaders().getFirst("Content-Type");
     if(tipo==null||!tipo.toLowerCase(java.util.Locale.ROOT).matches("application/json(?:\\s*;.*)?")){responder(e,415,"{}");return;}
     byte[] corpo=e.getRequestBody().readNBytes(4097);if(corpo.length>4096){responder(e,413,"{}");return;}
     var json=JSON.readTree(corpo);if(json==null||!json.isObject()){responder(e,400,"{}");return;}
     if(confirmacao){
      if(json.size()!=1||!json.has("osId")||!json.get("osId").isTextual()){responder(e,400,"{}");return;}
      String valor=json.get("osId").textValue();UUID os=UUID.fromString(valor);if(!os.toString().equals(valor))throw new IllegalArgumentException();
      resultado=repo.confirmar(requisicao,os);
     }else{
      if(json.size()!=2||!json.has("clienteId")||!json.has("veiculoId")||!json.get("clienteId").isIntegralNumber()||!json.get("veiculoId").isIntegralNumber()||!json.get("clienteId").canConvertToLong()||!json.get("veiculoId").canConvertToLong()){responder(e,400,"{}");return;}
      resultado=cancelamento?repo.cancelarSeCorresponde(requisicao,json.get("clienteId").longValue(),json.get("veiculoId").longValue()):repo.reservar(requisicao,json.get("clienteId").longValue(),json.get("veiculoId").longValue());
     }
    }
    if(resultado==null){responder(e,404,"{}");return;}
    var resposta=new java.util.LinkedHashMap<String,Object>();resposta.put("requisicaoId",resultado.requisicaoId().toString());resposta.put("clienteId",resultado.clienteId());resposta.put("veiculoId",resultado.veiculoId());resposta.put("estado",resultado.estado().name());resposta.put("osId",resultado.osId()==null?null:resultado.osId().toString());responder(e,200,JSON.writeValueAsString(resposta));
   }catch(ReservaAberturaOsRepository.Conflito ex){responder(e,409,"{}");}
   catch(ReservaAberturaOsRepository.Inelegivel ex){responder(e,422,"{}");}
   catch(com.fasterxml.jackson.core.JsonProcessingException ex){responder(e,400,"{}");}
   catch(IllegalArgumentException ex){responder(e,(confirmacao||cancelamento)&&"Reserva inexistente".equals(ex.getMessage())?404:400,"{}");}
   catch(SQLException ex){responder(e,503,"{}");}
  }
 }
 private static void listarPendentes(HttpExchange e,ReservaAberturaOsRepository repo)throws IOException{
  if(!"GET".equals(e.getRequestMethod())){e.getResponseHeaders().set("Allow","GET");responder(e,405,"{}");return;}
  try{
   UUID apos=null;String query=e.getRequestURI().getRawQuery();if(query!=null){if(!query.startsWith("apos=")||query.length()!=41)throw new IllegalArgumentException();String valor=query.substring(5);apos=UUID.fromString(valor);if(!apos.toString().equals(valor))throw new IllegalArgumentException();}
   var lista=repo.listarPendentes(apos);var out=JSON.createObjectNode();var itens=out.putArray("reservas");for(var item:lista.reservas())itens.addObject().put("requisicaoId",item.requisicaoId().toString()).put("clienteId",item.clienteId()).put("veiculoId",item.veiculoId()).put("criadaEm",item.criadaEm().toString());out.put("haMais",lista.haMais());responder(e,200,out.toString());
  }catch(IllegalArgumentException ex){responder(e,400,"{}");}catch(SQLException ex){responder(e,503,"{}");}
 }
 private static void responder(HttpExchange e,int status,String json)throws IOException{byte[] bytes=json.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");e.getResponseHeaders().set("Cache-Control","no-store");e.sendResponseHeaders(status,bytes.length);try(var out=e.getResponseBody()){out.write(bytes);}}
}
