package br.com.dgcar.customer;

import com.sun.net.httpserver.HttpExchange;
import br.com.dgcar.customer.security.AutorizadorLocal;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.security.MessageDigest;
import com.fasterxml.jackson.databind.ObjectMapper;

/** API experimental; por padrão escuta somente em loopback. */
public final class ApiLocalCustomer implements AutoCloseable {
 private static final Pattern CAMINHO=Pattern.compile("^/interno/v1/clientes/([1-9][0-9]*)/veiculos/([1-9][0-9]*)/elegibilidade$");
 private static final Pattern CONTATO=Pattern.compile("^/interno/v1/clientes/([1-9][0-9]*)/contato$");
 private static final ObjectMapper JSON=new ObjectMapper();
 private final HttpServer server;private final ExecutorService executor;
 private ApiLocalCustomer(HttpServer server,ExecutorService executor){this.server=server;this.executor=executor;}
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador)throws IOException{
  return iniciar(repo,porta,autorizador,null);
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo)throws IOException{
  return iniciar(repo,porta,autorizador,segredo,"127.0.0.1");
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo,String bind)throws IOException{
  return iniciar(repo,porta,autorizador,segredo,bind,cep->java.util.Optional.empty());
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo,String bind,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep)throws IOException{
  return iniciar(repo,porta,autorizador,segredo,bind,consultaCep,null,null);
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo,String bind,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep,ReservaAberturaOsRepository reservas,String segredoReservas)throws IOException{
  return iniciar(repo,porta,autorizador,segredo,bind,consultaCep,reservas,segredoReservas,null);
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo,String bind,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep,ReservaAberturaOsRepository reservas,String segredoReservas,String segredoCancelamento)throws IOException{
  return iniciar(repo,porta,autorizador,segredo,bind,consultaCep,reservas,segredoReservas,segredoCancelamento,null);
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo,String bind,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep,ReservaAberturaOsRepository reservas,String segredoReservas,String segredoCancelamento,CustomerRepository.VinculoOsVeiculo consultaOs)throws IOException{
  return iniciar(repo,porta,autorizador,segredo,bind,consultaCep,reservas,segredoReservas,segredoCancelamento,consultaOs,null);
 }
 public static ApiLocalCustomer iniciar(CustomerRepository repo,int porta,AutorizadorLocal autorizador,String segredo,String bind,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep,ReservaAberturaOsRepository reservas,String segredoReservas,String segredoCancelamento,CustomerRepository.VinculoOsVeiculo consultaOs,String segredoConsultaOs)throws IOException{
  java.util.Objects.requireNonNull(autorizador);
  if((reservas==null)!=(segredoReservas==null))throw new IllegalArgumentException("Configuracao de reservas incompleta");
  if(segredoReservas!=null&&(!segredoReservas.matches("[A-Za-z0-9_-]{32,256}")||segredoReservas.equals(segredo)))throw new IllegalArgumentException("Credencial de reservas invalida");
  if(segredoCancelamento!=null&&(reservas==null||!segredoCancelamento.matches("[A-Za-z0-9_-]{32,256}")||segredoCancelamento.equals(segredo)||segredoCancelamento.equals(segredoReservas)))throw new IllegalArgumentException("Credencial de cancelamento invalida");
  if(!"127.0.0.1".equals(bind)&&!"0.0.0.0".equals(bind))throw new IllegalArgumentException("Endereço de escuta inválido");
  if(segredo!=null&&!segredo.matches("[A-Za-z0-9_-]{32,256}"))throw new IllegalArgumentException("Credencial de serviço inválida");
  if(segredoConsultaOs!=null&&(!segredoConsultaOs.matches("[A-Za-z0-9_-]{32,256}")||segredoConsultaOs.equals(segredo)||segredoConsultaOs.equals(segredoReservas)||segredoConsultaOs.equals(segredoCancelamento)))throw new IllegalArgumentException("Credencial de consulta OS inválida");
  if(porta<0||porta>65535)throw new IllegalArgumentException("Porta inválida");
  var server=HttpServer.create(new InetSocketAddress(InetAddress.getByName(bind),porta),32);var executor=Executors.newFixedThreadPool(4);
  java.util.Objects.requireNonNull(consultaCep);server.setExecutor(executor);server.createContext("/interno/v1/clientes/",e->tratar(e,repo,autorizador,segredo,segredoConsultaOs));if(reservas!=null)server.createContext("/interno/v1/reservas-abertura/",e->ApiInternaReserva.tratar(e,reservas,segredoReservas,segredoCancelamento));server.createContext("/v1/clientes",e->CadastroLocal.tratar(e,repo,autorizador,false,consultaCep,consultaOs));server.createContext("/v1/veiculos",e->CadastroLocal.tratar(e,repo,autorizador,true,consultaCep,consultaOs));server.start();return new ApiLocalCustomer(server,executor);
 }
 public int porta(){return server.getAddress().getPort();}
 public void close(){server.stop(0);executor.shutdownNow();}
 private static void tratar(HttpExchange e,CustomerRepository repo,AutorizadorLocal autorizador,String segredo,String segredoConsultaOs)throws IOException{
  try(e){
   if(!"GET".equals(e.getRequestMethod())){e.getResponseHeaders().set("Allow","GET");responder(e,405,"{}");return;}
   var dados=Pattern.compile("^/interno/v1/clientes/([1-9][0-9]*)/veiculos/([1-9][0-9]*)/dados-os$").matcher(e.getRequestURI().getRawPath());
   if(dados.matches()){
    if(segredoConsultaOs==null||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}var cred=e.getRequestHeaders().get("X-DGCar-Service-Token");if(cred==null||cred.size()!=1||!MessageDigest.isEqual(segredoConsultaOs.getBytes(StandardCharsets.UTF_8),cred.get(0).getBytes(StandardCharsets.UTF_8))){responder(e,401,"{}");return;}
    try{var encontrado=repo.consultarDadosOs(Long.parseLong(dados.group(1)),Long.parseLong(dados.group(2)));if(encontrado.isEmpty()){responder(e,404,"{}");return;}responder(e,200,JSON.writeValueAsString(encontrado.get()));}catch(IllegalArgumentException ex){responder(e,400,"{}");}catch(SQLException ex){responder(e,503,"{}");}return;
   }
   var contato=CONTATO.matcher(e.getRequestURI().getRawPath());
   if(contato.matches()){
    if(segredo==null||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
    var credenciais=e.getRequestHeaders().get("X-DGCar-Service-Token");
    if(credenciais==null||credenciais.size()!=1||!MessageDigest.isEqual(segredo.getBytes(StandardCharsets.UTF_8),credenciais.get(0).getBytes(StandardCharsets.UTF_8))){responder(e,401,"{}");return;}
    try{
     var encontrado=repo.consultarContato(Long.parseLong(contato.group(1)));
     if(encontrado.isEmpty()){responder(e,404,"{}");return;}
     var resultado=new java.util.LinkedHashMap<String,Object>();resultado.put("clienteId",encontrado.get().clienteId());resultado.put("nome",encontrado.get().nome());resultado.put("email",encontrado.get().email());
     responder(e,200,JSON.writeValueAsString(resultado));
    }catch(NumberFormatException ex){responder(e,400,"{}");}catch(SQLException ex){responder(e,503,"{}");}
    return;
   }
   var autenticacao=autorizador.autorizar(e.getRequestHeaders().get("Authorization"));
   if(autenticacao==AutorizadorLocal.Resultado.NAO_AUTENTICADO){e.getResponseHeaders().set("WWW-Authenticate","Bearer");responder(e,401,"{}");return;}
   if(autenticacao==AutorizadorLocal.Resultado.PROIBIDO){responder(e,403,"{}");return;}
   var m=CAMINHO.matcher(e.getRequestURI().getRawPath());if(!m.matches()||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
   try{long cliente=Long.parseLong(m.group(1)),veiculo=Long.parseLong(m.group(2));responder(e,200,"{\"elegivel\":"+repo.elegivelParaOs(cliente,veiculo)+"}");}
   catch(NumberFormatException ex){responder(e,400,"{}");}catch(SQLException ex){responder(e,503,"{}");}
  }
 }
 private static void responder(HttpExchange e,int status,String json)throws IOException{byte[] b=json.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");e.getResponseHeaders().set("Cache-Control","no-store");e.sendResponseHeaders(status,b.length);try(var out=e.getResponseBody()){out.write(b);}}
}
