package br.com.dgcar.customer;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

/** Enriquecimento melhor esforço: erros do provedor não impedem o cadastro. */
public final class ConsultaViaCep {
 private final URI base;private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
 private final ObjectMapper json=new ObjectMapper();
 public ConsultaViaCep(String url){URI u=URI.create(url);if(!("https".equals(u.getScheme())||"http".equals(u.getScheme()))||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!u.getPath().endsWith("/"))throw new IllegalArgumentException("Endereço ViaCEP inválido");base=u;}
 public Optional<CustomerRepository.Endereco> buscar(String cep){
  if(cep==null||!cep.matches("[0-9]{8}|[0-9]{5}-[0-9]{3}"))return Optional.empty();String digitos=cep.replace("-","");
  try{var req=HttpRequest.newBuilder(base.resolve(digitos+"/json/")).timeout(Duration.ofSeconds(3)).GET().build();
   var resp=http.send(req,HttpResponse.BodyHandlers.ofInputStream());try(var body=resp.body()){
    if(resp.statusCode()!=200)return Optional.empty();byte[] b=body.readNBytes(8193);if(b.length>8192)return Optional.empty();var n=json.readTree(b);
    if(n==null||!n.isObject()||n.path("erro").asBoolean(false)||!n.path("cep").isTextual()||!digitos.equals(n.path("cep").asText().replace("-","")))return Optional.empty();
    String log=campo(n,"logradouro",200),bairro=campo(n,"bairro",100),cidade=campo(n,"localidade",100),uf=campo(n,"uf",2);
    if(uf!=null&&!uf.isEmpty()&&!uf.matches("[A-Z]{2}"))return Optional.empty();return Optional.of(new CustomerRepository.Endereco(log,bairro,cidade,uf==null||uf.isEmpty()?null:uf));
   }
  }catch(InterruptedException e){Thread.currentThread().interrupt();return Optional.empty();}catch(java.io.IOException|IllegalArgumentException e){return Optional.empty();}
 }
 private static String campo(com.fasterxml.jackson.databind.JsonNode n,String chave,int limite){var valor=n.path(chave);if(valor.isMissingNode()||valor.isNull())return null;if(!valor.isTextual()||valor.textValue().length()>limite)throw new IllegalArgumentException();return valor.textValue();}
}
