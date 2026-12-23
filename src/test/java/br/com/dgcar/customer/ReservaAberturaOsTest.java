package br.com.dgcar.customer;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import static org.junit.jupiter.api.Assertions.*;

class ReservaAberturaOsTest {
 @Test void rejeitaIdentificadoresInvalidosAntesDeAcessarBanco(){
  var repo=new ReservaAberturaOsRepository(new PGSimpleDataSource());assertThrows(NullPointerException.class,()->repo.reservar(null,1,1));assertThrows(IllegalArgumentException.class,()->repo.reservar(UUID.randomUUID(),0,1));assertThrows(IllegalArgumentException.class,()->repo.reservar(UUID.randomUUID(),1,0));assertThrows(NullPointerException.class,()->repo.confirmar(UUID.randomUUID(),null));
  assertThrows(IllegalArgumentException.class,()->repo.cancelarSeCorresponde(UUID.randomUUID(),0,1));assertThrows(NullPointerException.class,()->repo.cancelarSeCorresponde(null,1,1));
 }
}
