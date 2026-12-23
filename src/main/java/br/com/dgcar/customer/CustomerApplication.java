package br.com.dgcar.customer;

import com.rabbitmq.client.ConnectionFactory;
import br.com.dgcar.customer.security.AutorizadorLocal;
import org.flywaydb.core.Flyway;
import org.postgresql.ds.PGSimpleDataSource;

/** Processo local para publicação e consulta de elegibilidade. */
public final class CustomerApplication {
 private CustomerApplication() {}
 public static void main(String[] args) {
  try {
   var env=System.getenv();var db=new PGSimpleDataSource();
   db.setURL(obrigatoria("CUSTOMER_JDBC_URL"));db.setUser(obrigatoria("CUSTOMER_DB_USER"));db.setPassword(obrigatoria("CUSTOMER_DB_PASSWORD"));
   Flyway.configure().dataSource(db).load().migrate();
   ApiLocalCustomer api=null;
   if("true".equalsIgnoreCase(env.get("CUSTOMER_HTTP_LOCAL"))){
    int porta=Integer.parseInt(env.getOrDefault("CUSTOMER_HTTP_PORT","8083"));if(porta<=0||porta>65535)throw new IllegalArgumentException("Porta inválida");
    var autorizador=AutorizadorLocal.configurar(obrigatoria("CUSTOMER_PUBLIC_KEY_FILE"),obrigatoria("CUSTOMER_TOKEN_ISSUER"),obrigatoria("CUSTOMER_TOKEN_AUDIENCE"),obrigatoria("CUSTOMER_TOKEN_KEY_ID"));
    String bind=env.getOrDefault("CUSTOMER_HTTP_BIND","127.0.0.1");
    var viaCep=new ConsultaViaCep(env.getOrDefault("CUSTOMER_VIACEP_URL","https://viacep.com.br/ws/"));
    String tokenReservas=env.get("CUSTOMER_OS_ABERTURAS_TOKEN");
    String urlOs=env.get("CUSTOMER_OS_BASE_URL"),tokenVinculos=env.get("CUSTOMER_OS_VINCULOS_TOKEN");if((urlOs==null)!=(tokenVinculos==null))throw new IllegalArgumentException("Configuração OS incompleta");
    if(urlOs!=null&&tokenReservas==null)throw new IllegalArgumentException("Exclusão requer reservas habilitadas");
    var consultaOs=urlOs==null?null:new ConsultaVinculoOs(urlOs,tokenVinculos);
    api=ApiLocalCustomer.iniciar(new CustomerRepository(db),porta,autorizador,env.get("CUSTOMER_INTERNAL_TOKEN"),bind,viaCep::buscar,tokenReservas==null?null:new ReservaAberturaOsRepository(db),tokenReservas,env.get("CUSTOMER_OS_CANCELAMENTO_TOKEN"),consultaOs,env.get("CUSTOMER_OS_CONSULTA_TOKEN"));System.out.println("API local Customer em "+bind+":"+api.porta());
   }
   ApiLocalCustomer apiFinal=api;Runtime.getRuntime().addShutdownHook(new Thread(()->{if(apiFinal!=null)apiFinal.close();},"customer-shutdown"));
   String uri=env.get("CUSTOMER_RABBIT_URI");
   if(uri==null||uri.isBlank()){System.out.println("Customer: publicador desativado");return;}
   var factory=new ConnectionFactory();factory.setUri(uri);factory.setConnectionTimeout(5000);
   var publisher=new PublicadorStatus(db,factory);
   if("true".equalsIgnoreCase(env.get("CUSTOMER_HEALTH_ENABLED"))){
    int porta=Integer.parseInt(env.getOrDefault("CUSTOMER_HEALTH_PORT","8087"));if(porta<=0||porta>65535)throw new IllegalArgumentException("Porta inválida");
    var dbHealth=new PGSimpleDataSource();dbHealth.setURL(obrigatoria("CUSTOMER_JDBC_URL"));dbHealth.setUser(obrigatoria("CUSTOMER_DB_USER"));dbHealth.setPassword(obrigatoria("CUSTOMER_DB_PASSWORD"));dbHealth.setConnectTimeout(2);dbHealth.setSocketTimeout(2);
    var rabbitHealth=new ConnectionFactory();rabbitHealth.setUri(uri);rabbitHealth.setConnectionTimeout(2000);rabbitHealth.setHandshakeTimeout(2000);
    var publicadorThread=Thread.currentThread();var health=HealthServer.start(porta,publicadorThread::isAlive,dbHealth,rabbitHealth);
    Runtime.getRuntime().addShutdownHook(new Thread(health::close,"customer-health-shutdown"));
   }
   while(!Thread.currentThread().isInterrupted()) {
    try {if(!publisher.publicarUm())Thread.sleep(1000);}
    catch(InterruptedException e){Thread.currentThread().interrupt();}
    catch(Exception e){System.err.println("Falha na publicação de status: "+e.getClass().getSimpleName());Thread.sleep(3000);}
   }
  } catch(InterruptedException e){Thread.currentThread().interrupt();}
  catch(Exception e){System.err.println("Falha ao iniciar Customer: "+e.getClass().getSimpleName());System.exit(1);}
 }
 private static String obrigatoria(String nome){String valor=System.getenv(nome);if(valor==null||valor.isBlank())throw new IllegalArgumentException("Configuração ausente: "+nome);return valor;}
}
