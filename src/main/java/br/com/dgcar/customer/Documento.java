package br.com.dgcar.customer;

/** CPF ou CNPJ normalizado e validado pelos dígitos verificadores. */
final class Documento {
 private Documento() {}
 static String validar(String valor) {
  if (valor == null || !valor.matches("[0-9./-]{11,18}")) throw new IllegalArgumentException("Documento inválido");
  String d = valor.replaceAll("[./-]", "");
  if ((d.length()!=11 && d.length()!=14) || d.chars().distinct().count()==1) throw new IllegalArgumentException("Documento inválido");
  int[] p1 = d.length()==11 ? new int[]{10,9,8,7,6,5,4,3,2} : new int[]{5,4,3,2,9,8,7,6,5,4,3,2};
  int[] p2 = d.length()==11 ? new int[]{11,10,9,8,7,6,5,4,3,2} : new int[]{6,5,4,3,2,9,8,7,6,5,4,3,2};
  if (digito(d,p1)!=d.charAt(p1.length)-'0' || digito(d,p2)!=d.charAt(p2.length)-'0') throw new IllegalArgumentException("Documento inválido");
  return d;
 }
 private static int digito(String d,int[] pesos) {
  int soma=0; for(int i=0;i<pesos.length;i++) soma+=(d.charAt(i)-'0')*pesos[i];
  int resto=soma%11; return resto<2 ? 0 : 11-resto;
 }
}
