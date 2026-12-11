/*
 * EPH1 companion bridge firmware: ESP32 + CC1101 Sub-GHz + 1-Wire/iButton.
 *
 * The board speaks the EPH1 framed protocol over USB CDC/UART at 115200 baud:
 *
 *   offset 0..3   magic "EPH1"
 *   offset 4      version (1)
 *   offset 5      sequence
 *   offset 6      command
 *   offset 7..8   payload length, little-endian
 *   offset 9..N-1 payload, N = 9 + payload length
 *   offset N..N+1 CRC-16/CCITT-FALSE over bytes 0..N-1, little-endian
 *
 * The CC1101 runs in asynchronous serial mode. GDO0 carries the raw OOK/FSK bit
 * stream: an interrupt timestamps every level change on RX, and TX replays the
 * timestamped durations by toggling GDO0. This is the same "raw timing" model
 * the Flipper Zero uses for Sub-GHz captures, which keeps the app format
 * compatible.
 *
 * Safety: TX only replays caller-provided timings, never a stored library, and
 * the firmware never keys the radio for longer than the frame it was given.
 */

#include <Arduino.h>
#include <SPI.h>
#include <OneWire.h>

#ifndef EPH1_FIRMWARE_VERSION
#define EPH1_FIRMWARE_VERSION "1.0.0"
#endif

// ---------------------------------------------------------------------------
// Pinout (ESP32 dev module defaults). Change here if your wiring differs.
// ---------------------------------------------------------------------------
static const int PIN_SPI_SCK  = 18;
static const int PIN_SPI_MISO = 19;
static const int PIN_SPI_MOSI = 23;
static const int PIN_CC1101_CSN = 5;
static const int PIN_CC1101_GDO0 = 4;   // async data in/out
static const int PIN_ONEWIRE = 15;

// ---------------------------------------------------------------------------
// EPH1 protocol
// ---------------------------------------------------------------------------
static const uint8_t EPH1_VERSION = 1;
static const size_t EPH1_HEADER = 9;
static const size_t EPH1_MAX_PAYLOAD = 1024;
static const size_t EPH1_MAX_FRAME = EPH1_HEADER + EPH1_MAX_PAYLOAD + 2;
static const size_t EPH1_RX_BUFFER = 2048;

enum Eph1Command : uint8_t {
  CMD_PING = 0x01,
  CMD_DEVICE_INFO = 0x02,
  CMD_CC1101_RX_START = 0x10,
  CMD_CC1101_RX_STOP = 0x11,
  CMD_CC1101_TX = 0x12,
  CMD_CC1101_RX_EVENT = 0x13,
  CMD_ONEWIRE_READ = 0x20,
  CMD_ONEWIRE_EMULATE = 0x21,
  CMD_SDR_TUNE = 0x30,
};

static const uint8_t MOD_OOK = 0;
static const uint8_t MOD_2FSK = 1;
static const uint8_t MOD_GFSK = 2;

// 8-byte payload prefix (freq LE32, modulation, repeat, count LE16) plus 2 bytes per timing.
static const size_t MAX_TIMINGS = (EPH1_MAX_PAYLOAD - 8) / 2;

// ---------------------------------------------------------------------------
// CC1101 register addresses and strobes
// ---------------------------------------------------------------------------
static const uint8_t CC1101_IOCFG2 = 0x00;
static const uint8_t CC1101_IOCFG1 = 0x01;
static const uint8_t CC1101_IOCFG0 = 0x02;
static const uint8_t CC1101_FIFOTHR = 0x03;
static const uint8_t CC1101_SYNC1 = 0x04;
static const uint8_t CC1101_SYNC0 = 0x05;
static const uint8_t CC1101_PKTCTRL1 = 0x07;
static const uint8_t CC1101_PKTCTRL0 = 0x08;
static const uint8_t CC1101_ADDR = 0x09;
static const uint8_t CC1101_CHANNR = 0x0A;
static const uint8_t CC1101_FSCTRL1 = 0x0B;
static const uint8_t CC1101_FSCTRL0 = 0x0C;
static const uint8_t CC1101_FREQ2 = 0x0D;
static const uint8_t CC1101_FREQ1 = 0x0E;
static const uint8_t CC1101_FREQ0 = 0x0F;
static const uint8_t CC1101_MDMCFG4 = 0x10;
static const uint8_t CC1101_MDMCFG3 = 0x11;
static const uint8_t CC1101_MDMCFG2 = 0x12;
static const uint8_t CC1101_MDMCFG1 = 0x13;
static const uint8_t CC1101_MDMCFG0 = 0x14;
static const uint8_t CC1101_DEVIATN = 0x15;
static const uint8_t CC1101_MCSM1 = 0x17;
static const uint8_t CC1101_MCSM0 = 0x18;
static const uint8_t CC1101_FOCCFG = 0x19;
static const uint8_t CC1101_BSCFG = 0x1A;
static const uint8_t CC1101_AGCCTRL2 = 0x1B;
static const uint8_t CC1101_AGCCTRL1 = 0x1C;
static const uint8_t CC1101_AGCCTRL0 = 0x1D;
static const uint8_t CC1101_FREND1 = 0x21;
static const uint8_t CC1101_FREND0 = 0x22;
static const uint8_t CC1101_FSCAL3 = 0x23;
static const uint8_t CC1101_FSCAL2 = 0x24;
static const uint8_t CC1101_FSCAL1 = 0x25;
static const uint8_t CC1101_FSCAL0 = 0x26;
static const uint8_t CC1101_TEST2 = 0x2C;
static const uint8_t CC1101_TEST1 = 0x2D;
static const uint8_t CC1101_TEST0 = 0x2E;
static const uint8_t CC1101_PATABLE = 0x3E;

static const uint8_t CC1101_SRES = 0x30;
static const uint8_t CC1101_SRX = 0x34;
static const uint8_t CC1101_STX = 0x35;
static const uint8_t CC1101_SIDLE = 0x36;
static const uint8_t CC1101_SFRX = 0x3A;

static const uint8_t GDO_ASYNC_DATA_OUT = 0x0D; // GDOx serial data output (RX)
static const uint8_t GDO_ASYNC_DATA_IN = 0x2E;  // GDO0 is the TX data input in async mode

// ---------------------------------------------------------------------------
// Capture state shared with the GDO0 interrupt
// ---------------------------------------------------------------------------
static volatile bool captureActive = false;
static volatile bool captureOverflow = false;
static volatile uint32_t captureEdges = 0;
static volatile uint32_t captureLastEdgeUs = 0;
static volatile uint32_t captureLastEdgeMs = 0;
static volatile uint16_t captureTimings[MAX_TIMINGS];
static uint32_t captureFrequency = 433920000UL;
static uint8_t captureModulation = MOD_OOK;
static bool capturePending = false;

// 1-Wire emulation state
static OneWire oneWire(PIN_ONEWIRE);
static bool emulateActive = false;
static uint8_t emulateRom[8] = {0};

// ---------------------------------------------------------------------------
// Utilities
// ---------------------------------------------------------------------------
static uint16_t crc16(const uint8_t *data, size_t length) {
  uint16_t crc = 0xFFFF;
  for (size_t i = 0; i < length; i++) {
    crc ^= (uint16_t)data[i] << 8;
    for (uint8_t bit = 0; bit < 8; bit++) {
      crc = (crc & 0x8000) ? (uint16_t)((crc << 1) ^ 0x1021) : (uint16_t)(crc << 1);
    }
  }
  return crc;
}

static uint32_t readLe32(const uint8_t *p) {
  return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) |
         ((uint32_t)p[3] << 24);
}

static uint16_t readLe16(const uint8_t *p) {
  return (uint16_t)p[0] | ((uint16_t)p[1] << 8);
}

// The CC1101 tunes 300–348, 387–464 and 779–928 MHz; the gaps are not usable.
static bool isCc1101Frequency(uint32_t frequency) {
  return (frequency >= 300000000UL && frequency <= 348000000UL) ||
         (frequency >= 387000000UL && frequency <= 464000000UL) ||
         (frequency >= 779000000UL && frequency <= 928000000UL);
}

// ---------------------------------------------------------------------------
// CC1101 SPI
// ---------------------------------------------------------------------------
static void cc1101Select() {
  SPI.beginTransaction(SPISettings(4000000, MSBFIRST, SPI_MODE0));
  digitalWrite(PIN_CC1101_CSN, LOW);
  delayMicroseconds(1);
}

static void cc1101Deselect() {
  digitalWrite(PIN_CC1101_CSN, HIGH);
  SPI.endTransaction();
}

static void cc1101WriteReg(uint8_t addr, uint8_t value) {
  cc1101Select();
  SPI.transfer(addr & 0x7F);
  SPI.transfer(value);
  cc1101Deselect();
}

static void cc1101Strobe(uint8_t command) {
  cc1101Select();
  SPI.transfer(command);
  cc1101Deselect();
}

static void cc1101WriteBurst(uint8_t addr, const uint8_t *data, size_t length) {
  cc1101Select();
  SPI.transfer(addr | 0x40);
  for (size_t i = 0; i < length; i++) SPI.transfer(data[i]);
  cc1101Deselect();
}

static void cc1101Reset() {
  cc1101Strobe(CC1101_SRES);
  delay(10);
}

static void cc1101SetFrequency(uint32_t frequencyHz) {
  // f_xosc = 26 MHz; FREQ = f_carrier * 2^16 / f_xosc
  uint32_t value = (uint32_t)(((uint64_t)frequencyHz << 16) / 26000000ULL);
  cc1101WriteReg(CC1101_FREQ2, (value >> 16) & 0xFF);
  cc1101WriteReg(CC1101_FREQ1, (value >> 8) & 0xFF);
  cc1101WriteReg(CC1101_FREQ0, value & 0xFF);
}

static void cc1101ApplyPaTable(uint8_t modulation) {
  if (modulation == MOD_OOK) {
    // OOK: index 0 is the off level, index 1 the on level; PA_POWER=1 selects index 1.
    const uint8_t paTable[2] = {0x00, 0xC0};
    cc1101WriteBurst(CC1101_PATABLE, paTable, sizeof(paTable));
    cc1101WriteReg(CC1101_FREND0, 0x11);
  } else {
    // FSK/GFSK use PATABLE[0] as their ramp level, so keep it at full power.
    const uint8_t paTable[2] = {0xC0, 0x00};
    cc1101WriteBurst(CC1101_PATABLE, paTable, sizeof(paTable));
    cc1101WriteReg(CC1101_FREND0, 0x10);
  }
}

static void cc1101SetModulation(uint8_t modulation) {
  uint8_t mdmcfg2 = 0x30; // ASK/OOK by default, no preamble/sync
  switch (modulation) {
    case MOD_OOK:  mdmcfg2 = 0x30; break;
    case MOD_2FSK: mdmcfg2 = 0x00; break;
    case MOD_GFSK: mdmcfg2 = 0x10; break;
    // MOD_MSK requires packet mode; async serial transfer is rejected by the handlers.
    default:       mdmcfg2 = 0x30; break;
  }
  cc1101WriteReg(CC1101_MDMCFG2, mdmcfg2);
  cc1101ApplyPaTable(modulation);
}

static void cc1101Init() {
  pinMode(PIN_CC1101_CSN, OUTPUT);
  digitalWrite(PIN_CC1101_CSN, HIGH);
  pinMode(PIN_CC1101_GDO0, INPUT);
  SPI.begin(PIN_SPI_SCK, PIN_SPI_MISO, PIN_SPI_MOSI, PIN_CC1101_CSN);

  cc1101Reset();

  cc1101WriteReg(CC1101_IOCFG2, 0x0B);   // GDO2: carrier sense
  cc1101WriteReg(CC1101_IOCFG1, 0x2E);   // GDO1: unused (MISO shared)
  cc1101WriteReg(CC1101_IOCFG0, GDO_ASYNC_DATA_OUT);
  cc1101WriteReg(CC1101_FIFOTHR, 0x47);
  cc1101WriteReg(CC1101_SYNC1, 0xD3);
  cc1101WriteReg(CC1101_SYNC0, 0x91);
  cc1101WriteReg(CC1101_PKTCTRL1, 0x04);
  cc1101WriteReg(CC1101_PKTCTRL0, 0x30); // async serial mode, no CRC/whitening
  cc1101WriteReg(CC1101_ADDR, 0x00);
  cc1101WriteReg(CC1101_CHANNR, 0x00);
  cc1101WriteReg(CC1101_FSCTRL1, 0x06);
  cc1101WriteReg(CC1101_FSCTRL0, 0x00);
  cc1101WriteReg(CC1101_MDMCFG4, 0xF5);
  cc1101WriteReg(CC1101_MDMCFG3, 0x83);
  cc1101WriteReg(CC1101_MDMCFG2, 0x30);
  cc1101WriteReg(CC1101_MDMCFG1, 0x22);
  cc1101WriteReg(CC1101_MDMCFG0, 0xF8);
  cc1101WriteReg(CC1101_DEVIATN, 0x15);
  cc1101WriteReg(CC1101_MCSM1, 0x30);   // stay in RX/TX after packet
  cc1101WriteReg(CC1101_MCSM0, 0x18);   // auto-calibrate on IDLE->RX/TX
  cc1101WriteReg(CC1101_FOCCFG, 0x16);
  cc1101WriteReg(CC1101_BSCFG, 0x6C);
  cc1101WriteReg(CC1101_AGCCTRL2, 0x03);
  cc1101WriteReg(CC1101_AGCCTRL1, 0x40);
  cc1101WriteReg(CC1101_AGCCTRL0, 0x91);
  cc1101WriteReg(CC1101_FREND1, 0xB6);
  cc1101WriteReg(CC1101_FSCAL3, 0xE9);
  cc1101WriteReg(CC1101_FSCAL2, 0x2A);
  cc1101WriteReg(CC1101_FSCAL1, 0x00);
  cc1101WriteReg(CC1101_FSCAL0, 0x1F);
  cc1101WriteReg(CC1101_TEST2, 0x81);
  cc1101WriteReg(CC1101_TEST1, 0x35);
  cc1101WriteReg(CC1101_TEST0, 0x09);

  cc1101ApplyPaTable(MOD_OOK);

  cc1101Strobe(CC1101_SIDLE);
}

static void cc1101EnterRx() {
  cc1101Strobe(CC1101_SIDLE);
  cc1101WriteReg(CC1101_IOCFG0, GDO_ASYNC_DATA_OUT);
  cc1101WriteReg(CC1101_PKTCTRL0, 0x30);
  cc1101Strobe(CC1101_SFRX);
  cc1101Strobe(CC1101_SRX);
}

// ---------------------------------------------------------------------------
// GDO0 edge capture
// ---------------------------------------------------------------------------
static void IRAM_ATTR gdo0Edge() {
  if (!captureActive) return;
  uint32_t now = micros();
  if (captureEdges < MAX_TIMINGS) {
    uint32_t delta = now - captureLastEdgeUs;
    captureLastEdgeUs = now;
    if (delta == 0) delta = 1;
    if (delta > 0xFFFF) delta = 0xFFFF;
    captureTimings[captureEdges] = (uint16_t)delta;
    captureEdges = captureEdges + 1;
    captureLastEdgeMs = millis();
  } else {
    captureOverflow = true;
  }
}

static void startCapture(uint32_t frequency, uint8_t modulation) {
  captureFrequency = frequency;
  captureModulation = modulation;
  cc1101SetFrequency(frequency);
  cc1101SetModulation(modulation);
  cc1101EnterRx();

  captureEdges = 0;
  captureOverflow = false;
  capturePending = false;
  captureLastEdgeUs = micros();
  captureLastEdgeMs = millis();
  captureActive = true;
  attachInterrupt(digitalPinToInterrupt(PIN_CC1101_GDO0), gdo0Edge, CHANGE);
  Serial.printf("[EPH1] RX start %lu Hz mod=%u\n", (unsigned long)frequency, modulation);
}

static void stopCapture() {
  if (!captureActive) return;
  captureActive = false;
  detachInterrupt(digitalPinToInterrupt(PIN_CC1101_GDO0));
  cc1101Strobe(CC1101_SIDLE);
  capturePending = captureEdges > 0;
}

// ---------------------------------------------------------------------------
// Frame output
// ---------------------------------------------------------------------------
static void sendFrame(uint8_t sequence, uint8_t command, const uint8_t *payload,
                      size_t length) {
  if (length > EPH1_MAX_PAYLOAD) length = EPH1_MAX_PAYLOAD;
  uint8_t header[EPH1_HEADER] = {
      'E', 'P', 'H', '1', EPH1_VERSION, sequence, command,
      (uint8_t)(length & 0xFF), (uint8_t)((length >> 8) & 0xFF)};

  uint16_t crc = crc16(header, sizeof(header));
  // Update the CRC over the payload without allocating a second buffer.
  for (size_t i = 0; i < length; i++) {
    crc ^= (uint16_t)payload[i] << 8;
    for (uint8_t bit = 0; bit < 8; bit++) {
      crc = (crc & 0x8000) ? (uint16_t)((crc << 1) ^ 0x1021) : (uint16_t)(crc << 1);
    }
  }

  Serial.write(header, sizeof(header));
  if (length) Serial.write(payload, length);
  uint8_t trailer[2] = {(uint8_t)(crc & 0xFF), (uint8_t)((crc >> 8) & 0xFF)};
  Serial.write(trailer, sizeof(trailer));
}

static void emitCapture(uint8_t sequence) {
  uint16_t count = (uint16_t)captureEdges;
  if (count > MAX_TIMINGS) count = MAX_TIMINGS;
  uint8_t payload[EPH1_MAX_PAYLOAD];
  payload[0] = (uint8_t)(captureFrequency & 0xFF);
  payload[1] = (uint8_t)((captureFrequency >> 8) & 0xFF);
  payload[2] = (uint8_t)((captureFrequency >> 16) & 0xFF);
  payload[3] = (uint8_t)((captureFrequency >> 24) & 0xFF);
  payload[4] = captureModulation;
  payload[5] = (uint8_t)(count & 0xFF);
  payload[6] = (uint8_t)((count >> 8) & 0xFF);
  for (uint16_t i = 0; i < count; i++) {
    uint16_t value = captureTimings[i];
    payload[7 + i * 2] = (uint8_t)(value & 0xFF);
    payload[8 + i * 2] = (uint8_t)((value >> 8) & 0xFF);
  }
  sendFrame(sequence, CMD_CC1101_RX_EVENT, payload, 7 + (size_t)count * 2);
}

// ---------------------------------------------------------------------------
// Transmit a raw timing sequence
// ---------------------------------------------------------------------------
static void transmitRaw(uint32_t frequency, uint8_t modulation, uint8_t repeat,
                        const uint16_t *timings, size_t count) {
  if (count == 0) return;
  if (repeat == 0) repeat = 1;

  cc1101SetFrequency(frequency);
  cc1101SetModulation(modulation);
  cc1101Strobe(CC1101_SIDLE);
  cc1101WriteReg(CC1101_IOCFG0, GDO_ASYNC_DATA_IN);
  cc1101WriteReg(CC1101_PKTCTRL0, 0x30);

  pinMode(PIN_CC1101_GDO0, OUTPUT);
  digitalWrite(PIN_CC1101_GDO0, LOW);
  cc1101Strobe(CC1101_STX);
  delay(1);

  for (uint8_t r = 0; r < repeat; r++) {
    bool level = true; // first timing is a mark (carrier on)
    for (size_t i = 0; i < count; i++) {
      digitalWrite(PIN_CC1101_GDO0, level ? HIGH : LOW);
      delayMicroseconds(timings[i]);
      level = !level;
    }
    digitalWrite(PIN_CC1101_GDO0, LOW);
    delayMicroseconds(200);
  }

  cc1101Strobe(CC1101_SIDLE);
  pinMode(PIN_CC1101_GDO0, INPUT);
  cc1101EnterRx();
}

// ---------------------------------------------------------------------------
// 1-Wire
// ---------------------------------------------------------------------------
static bool readOneWireRom(uint8_t *rom) {
  oneWire.reset_search();
  if (!oneWire.search(rom)) return false;
  // A DS1990A iButton replies to a single-device read; return the first ROM.
  return true;
}

// Reads one write slot the master drives: 1, 0, or -1 when no slot starts (bus idle).
static int readOneWireWriteBit() {
  uint32_t start = micros();
  while (digitalRead(PIN_ONEWIRE) == HIGH && micros() - start < 1000) {
    // wait for the master's falling edge
  }
  if (digitalRead(PIN_ONEWIRE) != LOW) return -1;
  uint32_t edge = micros();
  // A write-1 releases the line early, a write-0 holds it for the whole slot.
  while (micros() - edge < 15) {
  }
  int value = digitalRead(PIN_ONEWIRE) == HIGH ? 1 : 0;
  while (micros() - edge < 65) {
    // finish the slot before looking for the next one
  }
  return value;
}

// Best-effort DS1990A-style emulation. The master must issue a reset pulse; we
// answer with a presence pulse, accept the 0x33 Read ROM command, and then clock
// out the stored 64-bit ROM on the read slots the master creates. This
// intentionally drives the bus open-drain.
static void emulateOneWireStep() {
  if (!emulateActive) return;
  pinMode(PIN_ONEWIRE, INPUT_PULLUP);
  if (digitalRead(PIN_ONEWIRE) != LOW) return;

  uint32_t start = micros();
  while (digitalRead(PIN_ONEWIRE) == LOW && micros() - start < 3000) {
    // wait for the reset pulse to end
  }
  if (micros() - start < 400) return; // not a reset pulse

  delayMicroseconds(30);
  pinMode(PIN_ONEWIRE, OUTPUT);
  digitalWrite(PIN_ONEWIRE, LOW);
  delayMicroseconds(60);
  pinMode(PIN_ONEWIRE, INPUT_PULLUP);
  delayMicroseconds(60);

  // DS1990A only answers Read ROM (0x33); read the command before shifting data.
  uint8_t command = 0;
  for (int bit = 0; bit < 8; bit++) {
    int bitValue = readOneWireWriteBit();
    if (bitValue < 0) return; // master stopped clocking
    command |= (uint8_t)(bitValue << bit);
  }
  if (command != 0x33) {
    // Other ROM commands (Match ROM, Search ROM, ...) are not emulated.
    return;
  }

  for (int bit = 0; bit < 64; bit++) {
    bool value = (emulateRom[bit >> 3] >> (bit & 7)) & 1;
    uint32_t slotStart = micros();
    while (digitalRead(PIN_ONEWIRE) == HIGH && micros() - slotStart < 1000) {
      // wait for the master to start the read slot
    }
    if (digitalRead(PIN_ONEWIRE) != LOW) return; // master stopped clocking
    uint32_t edge = micros();
    if (!value) {
      // A zero bit is held low briefly, timed from the master's falling edge.
      pinMode(PIN_ONEWIRE, OUTPUT);
      digitalWrite(PIN_ONEWIRE, LOW);
      while (micros() - edge < 15) {
      }
      pinMode(PIN_ONEWIRE, INPUT_PULLUP);
    }
    // Release the line for a one bit and in both cases spend the rest of the slot.
    while (micros() - edge < 60) {
    }
  }
}

// ---------------------------------------------------------------------------
// Command handling
// ---------------------------------------------------------------------------
static void handleFrame(uint8_t sequence, uint8_t command, const uint8_t *payload,
                        size_t length) {
  switch (command) {
    case CMD_PING:
      sendFrame(sequence, CMD_PING, nullptr, 0);
      break;

    case CMD_DEVICE_INFO: {
      char info[64];
      snprintf(info, sizeof(info), "ESP32 EPH1 CC1101 %s", EPH1_FIRMWARE_VERSION);
      sendFrame(sequence, CMD_DEVICE_INFO, (const uint8_t *)info, strlen(info));
      break;
    }

    case CMD_CC1101_RX_START: {
      if (length < 5) {
        sendFrame(sequence, CMD_CC1101_RX_START, (const uint8_t *)"bad-payload", 11);
        break;
      }
      uint32_t frequency = readLe32(payload);
      uint8_t modulation = payload[4];
      if (!isCc1101Frequency(frequency)) {
        sendFrame(sequence, CMD_CC1101_RX_START, (const uint8_t *)"bad-frequency", 13);
        break;
      }
      if (modulation > MOD_GFSK) {
        sendFrame(sequence, CMD_CC1101_RX_START, (const uint8_t *)"bad-modulation", 14);
        break;
      }
      stopCapture();
      startCapture(frequency, modulation);
      sendFrame(sequence, CMD_CC1101_RX_START, nullptr, 0);
      break;
    }

    case CMD_CC1101_RX_STOP: {
      stopCapture();
      // The capture (if any) is emitted by loop() with this sequence number.
      if (capturePending) {
        emitCapture(sequence);
        capturePending = false;
      }
      sendFrame(sequence, CMD_CC1101_RX_STOP, nullptr, 0);
      break;
    }

    case CMD_CC1101_TX: {
      if (length < 8) {
        sendFrame(sequence, CMD_CC1101_TX, (const uint8_t *)"bad-payload", 11);
        break;
      }
      uint32_t frequency = readLe32(payload);
      uint8_t modulation = payload[4];
      uint8_t repeat = payload[5];
      size_t count = readLe16(payload + 6);
      if (!isCc1101Frequency(frequency)) {
        sendFrame(sequence, CMD_CC1101_TX, (const uint8_t *)"bad-frequency", 13);
        break;
      }
      if (modulation > MOD_GFSK) {
        sendFrame(sequence, CMD_CC1101_TX, (const uint8_t *)"bad-modulation", 14);
        break;
      }
      if (count == 0 || count > MAX_TIMINGS || length < 8 + count * 2) {
        sendFrame(sequence, CMD_CC1101_TX, (const uint8_t *)"bad-timings", 11);
        break;
      }
      if (repeat > 10) repeat = 10;
      uint16_t timings[MAX_TIMINGS];
      for (size_t i = 0; i < count; i++) {
        timings[i] = readLe16(payload + 8 + i * 2);
        if (timings[i] == 0) timings[i] = 1;
      }
      // TX retunes the radio; stop and flush any capture first so the reported capture keeps the
      // configuration it was recorded with.
      if (captureActive) {
        stopCapture();
        if (capturePending) {
          emitCapture(sequence);
          capturePending = false;
        }
      }
      transmitRaw(frequency, modulation, repeat, timings, count);
      sendFrame(sequence, CMD_CC1101_TX, nullptr, 0);
      break;
    }

    case CMD_ONEWIRE_READ: {
      uint8_t rom[8] = {0};
      if (readOneWireRom(rom)) {
        sendFrame(sequence, CMD_ONEWIRE_READ, rom, sizeof(rom));
      } else {
        sendFrame(sequence, CMD_ONEWIRE_READ, nullptr, 0);
      }
      break;
    }

    case CMD_ONEWIRE_EMULATE: {
      if (length >= 8) {
        memcpy(emulateRom, payload, 8);
        emulateActive = true;
        sendFrame(sequence, CMD_ONEWIRE_EMULATE, emulateRom, sizeof(emulateRom));
      } else {
        emulateActive = false;
        sendFrame(sequence, CMD_ONEWIRE_EMULATE, nullptr, 0);
      }
      break;
    }

    case CMD_SDR_TUNE:
      sendFrame(sequence, CMD_SDR_TUNE, (const uint8_t *)"no-sdr", 6);
      break;

    default:
      sendFrame(sequence, command, (const uint8_t *)"unknown", 7);
      break;
  }
}

// ---------------------------------------------------------------------------
// Serial framing
// ---------------------------------------------------------------------------
static uint8_t rxBuffer[EPH1_RX_BUFFER];
static size_t rxLength = 0;

static void pollSerial() {
  while (Serial.available() > 0 && rxLength < sizeof(rxBuffer)) {
    rxBuffer[rxLength++] = (uint8_t)Serial.read();
  }

  size_t offset = 0;
  while (rxLength - offset >= EPH1_HEADER + 2) {
    if (rxBuffer[offset] != 'E' || rxBuffer[offset + 1] != 'P' ||
        rxBuffer[offset + 2] != 'H' || rxBuffer[offset + 3] != '1') {
      offset++;
      continue;
    }
    if (rxBuffer[offset + 4] != EPH1_VERSION) {
      offset++;
      continue;
    }
    uint16_t payloadLength = readLe16(rxBuffer + offset + 7);
    if (payloadLength > EPH1_MAX_PAYLOAD) {
      offset++;
      continue;
    }
    size_t total = EPH1_HEADER + payloadLength + 2;
    if (rxLength - offset < total) break;

    uint16_t crc = crc16(rxBuffer + offset, EPH1_HEADER + payloadLength);
    uint16_t stored = readLe16(rxBuffer + offset + EPH1_HEADER + payloadLength);
    if (crc == stored) {
      handleFrame(rxBuffer[offset + 5], rxBuffer[offset + 6],
                  rxBuffer + offset + EPH1_HEADER, payloadLength);
      // Only a validated frame consumes its declared length.
      offset += total;
    } else {
      // Keep scanning one byte later: the magic may be embedded in a bad candidate.
      offset += 1;
    }
  }

  if (offset > 0) {
    memmove(rxBuffer, rxBuffer + offset, rxLength - offset);
    rxLength -= offset;
  }
}

void setup() {
  Serial.begin(115200);
  delay(200);
  cc1101Init();
  pinMode(PIN_ONEWIRE, INPUT_PULLUP);
  Serial.println("[EPH1] ESP32 CC1101 bridge ready");
}

void loop() {
  pollSerial();

  // A burst ends when the line has been quiet for a while, or as soon as the
  // buffer is full; emit it without waiting for the user to press Stop.
  if (captureActive && captureEdges > 0) {
    uint32_t idleMs = millis() - captureLastEdgeMs;
    if (captureOverflow || idleMs > 250) {
      stopCapture();
    }
  }
  if (capturePending) {
    emitCapture(0);
    capturePending = false;
  }

  emulateOneWireStep();
}
