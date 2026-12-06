CC ?= clang
CFLAGS ?= -O2 -Wall -Wextra -Werror -std=c11
TARGET ?= ethdos

$(TARGET): ethdos.c
	$(CC) $(CFLAGS) -o $@ $<

clean:
	rm -f $(TARGET) libethdos.so

.PHONY: clean
