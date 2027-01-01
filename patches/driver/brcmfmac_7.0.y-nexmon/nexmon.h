/* SPDX-License-Identifier: ISC */
#ifndef BRCMFMAC_NEXMON_H
#define BRCMFMAC_NEXMON_H

#include "core.h"
#include "bus.h"

/* Values for BRCMF_C_SET_MONITOR understood by nexmon patched firmware */
#define NEXMON_MONITOR_IEEE80211	1
#define NEXMON_MONITOR_RADIOTAP		2

/*
 * Nexmon firmware for BCDC devices (SDIO and USB) delivers monitor frames as
 * ordinary data on an interface that has to be created in the firmware.
 * MSGBUF devices (PCIe) flag monitor frames in the rx completion, which
 * msgbuf.c passes to drvr->mon_if, so they use the stock host-only interface.
 */
static inline bool brcmf_nexmon_fw_mon_if(struct brcmf_pub *drvr)
{
	return drvr->bus_if->proto_type == BRCMF_PROTO_BCDC;
}

#endif /* BRCMFMAC_NEXMON_H */
