package br.com.dgcar.customer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.ConnectionFactory;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;

public final class PublicadorStatus {
 private final DataSource db;private final ConnectionFactory rabbit;
 public PublicadorStatus(DataSource db,ConnectionFactory rabbit){this.db=Objects.requireNonNull(db);this.rabbit=Objects.requireNonNull(rabbit);}
 public boolean publicarUm()throws Exception{
  try(Connection c=db.getConnection()){c.setAutoCommit(false);try{
   try(PreparedStatement p=c.prepareStatement("SELECT id,cliente_id,status,versao,correlation_id,ocorrido_em FROM customer_outbox WHERE publicado_em IS NULL ORDER BY ocorrido_em,id FOR UPDATE SKIP LOCKED LIMIT 1");ResultSet r=p.executeQuery()){
    if(!r.next()){c.commit();return false;}var id=r.getObject(1);
    var envelope=Map.of("messageId",id.toString(),"type","ClienteStatusAlterado","version",1,"occurredAt",r.getTimestamp(6).toInstant().toString(),"correlationId",r.getObject(5).toString(),"payload",Map.of("clienteId",r.getLong(2),"status",r.getString(3),"versao",r.getLong(4)));
    byte[] corpo=new ObjectMapper().writeValueAsBytes(envelope);
    try(var conexao=rabbit.newConnection();var canal=conexao.createChannel()){
     canal.exchangeDeclare("dgcar.eventos.v1","topic",true);canal.confirmSelect();var retornada=new AtomicBoolean();canal.addReturnListener((code,text,exchange,key,props,body)->retornada.set(true));
     canal.basicPublish("dgcar.eventos.v1","customer.status.v1",true,new AMQP.BasicProperties.Builder().deliveryMode(2).contentType("application/json").messageId(id.toString()).build(),corpo);
     canal.waitForConfirmsOrDie(5000);if(retornada.get())throw new IllegalStateException("Evento sem rota");
    }
    try(PreparedStatement atualiza=c.prepareStatement("UPDATE customer_outbox SET publicado_em=CURRENT_TIMESTAMP WHERE id=?")){atualiza.setObject(1,id);atualiza.executeUpdate();}c.commit();return true;
   }
  }catch(Exception e){c.rollback();throw e;}}
 }
}
