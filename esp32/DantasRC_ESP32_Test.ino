#include <WiFi.h>
#include <WiFiUdp.h>

// Firmware de comunicação/teste. Ainda NÃO comanda o TB6612FNG nem o SG90.
const char* AP_SSID = "DANTAS_RC";
const char* AP_PASS = "dantasrc26";
const uint16_t UDP_PORT = 4210;
const uint32_t FAILSAFE_MS = 300;

WiFiUDP udp;
char packet[160];
uint32_t lastPacketMs = 0;
int xAxis = 0, yAxis = 0, rxAxis = 0, ryAxis = 0;
int leftTrigger = 0, rightTrigger = 0;
int buttons = 0, emergency = 1;
bool failsafe = true;

void stopOutputs() {
  // Na versão de hardware, esta função desligará o PWM do motor e centralizará o servo.
  yAxis = 0;
  rightTrigger = 0;
}

void setup() {
  Serial.begin(115200);
  WiFi.mode(WIFI_AP);
  WiFi.softAP(AP_SSID, AP_PASS);
  udp.begin(UDP_PORT);

  Serial.println();
  Serial.println("Dantas RC — receptor UDP de teste");
  Serial.print("Rede: "); Serial.println(AP_SSID);
  Serial.print("IP: "); Serial.println(WiFi.softAPIP());
  Serial.print("Porta UDP: "); Serial.println(UDP_PORT);
  Serial.println("Aguardando pacote DRC1...");
}

void loop() {
  int size = udp.parsePacket();
  if (size > 0) {
    int n = udp.read(packet, sizeof(packet) - 1);
    if (n > 0) {
      packet[n] = '\0';
      int parsed = sscanf(packet, "DRC1,%d,%d,%d,%d,%d,%d,%d,%d",
                          &xAxis, &yAxis, &rxAxis, &ryAxis,
                          &leftTrigger, &rightTrigger, &buttons, &emergency);
      if (parsed == 8) {
        lastPacketMs = millis();
        failsafe = false;
        if (emergency) stopOutputs();
        Serial.printf("X=%d Y=%d RX=%d RY=%d LT=%d RT=%d B=%d EMG=%d\n",
                      xAxis, yAxis, rxAxis, ryAxis, leftTrigger, rightTrigger, buttons, emergency);
      } else {
        Serial.print("Pacote inválido: ");
        Serial.println(packet);
      }
    }
  }

  if (millis() - lastPacketMs > FAILSAFE_MS) {
    if (!failsafe) Serial.println("FAILSAFE: comunicação perdida — saídas em zero");
    failsafe = true;
    emergency = 1;
    stopOutputs();
  }
}
