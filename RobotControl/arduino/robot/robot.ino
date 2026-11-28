// Firmware de prueba para el robot: Arduino + HC-05/HC-06 + puente H L298N.
// Recibe lo que envía la app:
//   F adelante   B atrás   L izquierda   R derecha   S stop
//   G adelante+izq   I adelante+der   H atrás+izq   J atrás+der
//   V<0-255>\n  velocidad
//
// Conexión HC-05: TX -> pin 2, RX -> pin 3 (con divisor de voltaje 5V->3.3V en RX).

#include <SoftwareSerial.h>

SoftwareSerial bt(2, 3);   // RX, TX del Arduino

const int ENA = 5, IN1 = 6, IN2 = 7;      // motor izquierdo
const int ENB = 10, IN3 = 8, IN4 = 9;     // motor derecho

int velocidad = 150;
int ultIzq = 0, ultDer = 0;               // último movimiento, para reaplicar al cambiar velocidad

// izq y der van de -100 a 100 (% de la velocidad; negativo = marcha atrás)
void motores(int izq, int der) {
  ultIzq = izq; ultDer = der;
  digitalWrite(IN1, izq > 0); digitalWrite(IN2, izq < 0);
  digitalWrite(IN3, der > 0); digitalWrite(IN4, der < 0);
  analogWrite(ENA, (long)velocidad * abs(izq) / 100);
  analogWrite(ENB, (long)velocidad * abs(der) / 100);
}

void setup() {
  int pines[] = {ENA, IN1, IN2, ENB, IN3, IN4};
  for (int p : pines) pinMode(p, OUTPUT);
  bt.begin(9600);                         // velocidad por defecto del HC-05/06
  motores(0, 0);
}

void loop() {
  if (!bt.available()) return;
  char c = bt.read();
  switch (c) {
    case 'F': motores( 100,  100); break;
    case 'B': motores(-100, -100); break;
    case 'L': motores(-100,  100); break;   // gira sobre su eje
    case 'R': motores( 100, -100); break;
    case 'G': motores(  40,  100); break;   // curva adelante-izquierda
    case 'I': motores( 100,   40); break;   // curva adelante-derecha
    case 'H': motores( -40, -100); break;   // curva atrás-izquierda
    case 'J': motores(-100,  -40); break;   // curva atrás-derecha
    case 'S': motores(   0,    0); break;
    case 'V':
      velocidad = constrain(bt.parseInt(), 0, 255);
      motores(ultIzq, ultDer);              // aplica la nueva velocidad en el momento
      break;
  }
}
