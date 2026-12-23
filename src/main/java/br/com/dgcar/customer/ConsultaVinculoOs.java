package br.com.dgcar.customer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Consulta a existência de ordens no serviço proprietário. */
public final class ConsultaVinculoOs implements CustomerRepository.VinculoOsVeiculo {
 private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 private final URI base;private final String token;private final HttpClient http;
 public ConsultaVinculoOs(String endereco,String token){
  URI uri=URI.create(endereco);if(!("http".equals(uri.getScheme())||"https".equals(uri.getScheme()))||uri.getHost()==null||uri.getPort()==0||uri.getPort()>65535||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||!(uri.getRawPath().isEmpty()||"/".equals(uri.getRawPath())))throw new IllegalArgumentException("Endereço OS inválido");
  if(token==null||!token.matches("[A-Za-z0-9_-]{32,256}"))throw new IllegalArgumentException("Credencial OS inválida");
  this.base=uri;this.token=token;this.http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
 }
 public boolean possuiOrdens(long veiculo)throws IOException{return consultar("veiculos",veiculo);}
 @Override public boolean possuiOrdensCliente(long cliente)throws IOException{return consultar("clientes",cliente);}
 private boolean consultar(String tipo,long id)throws IOException{
  if(id<=0)throw new IllegalArgumentException("Identificador inválido");
  try{var req=HttpRequest.newBuilder(base.resolve("/interno/v1/vinculos/"+tipo+"/"+id+"/ordens")).timeout(Duration.ofSeconds(3)).header("X-DGCar-Service-Token",token).GET().build();var resp=http.send(req,HttpResponse.BodyHandlers.ofInputStream());try(var corpo=resp.body()){if(resp.statusCode()!=200)throw new IOException("OS indisponível");byte[] bytes=corpo.readNBytes(1025);if(bytes.length>1024)throw new IOException("Resposta excessiva");var json=JSON.readTree(bytes);if(json==null||!json.isObject()||json.size()!=1||!json.path("possuiOrdens").isBoolean())throw new IOException("Resposta inválida");return json.path("possuiOrdens").booleanValue();}}
  catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Consulta interrompida",ex);}
  catch(RuntimeException ex){throw new IOException("Consulta inválida",ex);}
 }
}
