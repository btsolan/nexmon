# SPDX-License-Identifier: ISC
#
# Makefile fragment for Broadcom 802.11 Networking Device Driver
#
# Copyright (c) 2010 Broadcom Corporation
#

# NEXMON: kbuild sets KERNELRELEASE, without it make was started in this folder
ifneq ($(KERNELRELEASE),)

clean-files := .signed

ccflags-y += \
	-I $(src) \
	-I $(src)/include

obj-$(CONFIG_BRCMFMAC) += brcmfmac.o
brcmfmac-objs += \
		cfg80211.o \
		chip.o \
		fwil.o \
		fweh.o \
		p2p.o \
		proto.o \
		common.o \
		core.o \
		firmware.o \
		fwvid.o \
		feature.o \
		btcoex.o \
		vendor.o \
		pno.o \
		xtlv.o
brcmfmac-$(CONFIG_BRCMFMAC_PROTO_BCDC) += \
		bcdc.o \
		fwsignal.o
brcmfmac-$(CONFIG_BRCMFMAC_PROTO_MSGBUF) += \
		commonring.o \
		flowring.o \
		msgbuf.o
brcmfmac-$(CONFIG_BRCMFMAC_SDIO) += \
		sdio.o \
		bcmsdh.o
brcmfmac-$(CONFIG_BRCMFMAC_USB) += \
		usb.o
brcmfmac-$(CONFIG_BRCMFMAC_PCIE) += \
		pcie.o
brcmfmac-$(CONFIG_BRCMDBG) += \
		debug.o
brcmfmac-$(CONFIG_BRCM_TRACING) += \
		tracepoint.o
brcmfmac-$(CONFIG_OF) += \
		of.o
brcmfmac-$(CONFIG_DMI) += \
		dmi.o
brcmfmac-$(CONFIG_ACPI) += \
		acpi.o

ifeq ($(CONFIG_BRCMFMAC),m)
obj-m += wcc/
obj-m += cyw/
obj-m += bca/
else
brcmfmac-$(CONFIG_BRCMFMAC) += wcc/core.o
brcmfmac-$(CONFIG_BRCMFMAC) += cyw/core.o
brcmfmac-$(CONFIG_BRCMFMAC) += bca/core.o
endif

else # NEXMON: build, sign and load the modules, see docs/build.md

KVER	 ?= $(shell uname -r)
KDIR	 ?= /lib/modules/$(KVER)/build
# key for Secure Boot, it has to be enrolled on this machine
MOK_KEY	 ?= /var/lib/shim-signed/mok/MOK.priv
MOK_CERT ?= /var/lib/shim-signed/mok/MOK.der
JOBS	 ?= 4

VENDORS	:= wcc cyw bca
MODS	:= brcmfmac.ko $(foreach v,$(VENDORS),$(v)/brcmfmac-$(v).ko)
SUDO	:= $(if $(filter 0,$(shell id -u)),,sudo)
# setup_env.sh exports the settings of the firmware compiler
KMAKE	:= env -u ARCH -u SUBARCH -u CROSS_COMPILE $(MAKE) -C $(KDIR) M=$(CURDIR)
# only needed until the next reboot, therefore in /run
MODPROBE_CONF := /run/modprobe.d/brcmfmac-nexmon.conf
# Y if the running kernel refuses modules without a valid signature
SIG_ENFORCE := $(shell cat /sys/module/module/parameters/sig_enforce 2>/dev/null)

all: modules

modules:
	+$(KMAKE) -j$(JOBS) modules

# .signed is newer than all modules that are already signed
sign: modules
	@$(SUDO) test -f $(MOK_KEY) -a -f $(MOK_CERT) || { \
		echo "No signing key found, set MOK_KEY and MOK_CERT to a key enrolled on this machine"; exit 1; }
	@set -e; for m in $(MODS); do \
		if [ ! -e .signed ] || [ $$m -nt .signed ] || [ $(MOK_CERT) -nt .signed ]; then \
			echo "  SIGN    $$m"; \
			$(SUDO) $(KDIR)/scripts/sign-file sha512 $(MOK_KEY) $(MOK_CERT) $$m; \
			$(SUDO) chown --reference=Makefile $$m; \
		fi; \
	done; touch .signed

# brcmfmac requests its vendor module as soon as it finds an adapter. The
# modprobe configuration makes that load our module instead of the stock one.
load: $(if $(filter Y,$(SIG_ENFORCE)),sign,modules)
	@[ "$(KVER)" = "$$(uname -r)" ] || { \
		echo "Built for $(KVER), but $$(uname -r) is running"; exit 1; }
	@$(MAKE) --no-print-directory unload
	@set -e; \
	trap 'echo "Loading failed, see dmesg. To return to the stock driver: make unload && sudo modprobe brcmfmac"' EXIT; \
	$(SUDO) modprobe -a cfg80211 brcmutil; \
	$(SUDO) mkdir -p $(dir $(MODPROBE_CONF)); \
	for v in $(VENDORS); do \
		echo "install brcmfmac-$$v insmod $(CURDIR)/$$v/brcmfmac-$$v.ko"; \
	done | $(SUDO) tee $(MODPROBE_CONF) >/dev/null; \
	echo "  INSMOD  brcmfmac.ko"; \
	$(SUDO) insmod brcmfmac.ko; \
	for v in $(VENDORS); do \
		if ! grep -q "^brcmfmac_$$v " /proc/modules; then \
			echo "  INSMOD  $$v/brcmfmac-$$v.ko"; \
			$(SUDO) insmod $$v/brcmfmac-$$v.ko || grep -q "^brcmfmac_$$v " /proc/modules; \
		fi; \
	done; \
	trap - EXIT; \
	echo "Loaded brcmfmac $$(cat /sys/module/brcmfmac/version)"

# unloads the stock driver as well
unload:
	@set -e; for m in $(foreach v,$(VENDORS),brcmfmac_$(v)) brcmfmac; do \
		if grep -q "^$$m " /proc/modules; then \
			echo "  RMMOD   $$m"; \
			$(SUDO) rmmod $$m; \
		fi; \
	done
	@$(SUDO) rm -f $(MODPROBE_CONF)

clean:
	+$(KMAKE) clean

.PHONY: all modules sign load unload clean

endif
