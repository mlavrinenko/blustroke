/* PCA10059 (nRF52840 Dongle) running Nordic's Open Bootloader.
 *
 * The MBR sits at 0x0 and hands control to the application at 0x1000, so the
 * vector table and everything the linker places in FLASH start there. The
 * bootloader and its settings pages occupy 0xE0000..0x100000 and must not be
 * linked into the image: an over-long image would be rejected or, worse,
 * overwrite the DFU settings that decide whether a valid application exists.
 *
 * RAM is the full 256 KiB: the SDC/MPSL path links the controller into the
 * image and reserves its own RAM internally, so there is no SoftDevice region
 * to carve out here.
 */
MEMORY
{
  FLASH : ORIGIN = 0x00001000, LENGTH = 0x000DF000
  RAM   : ORIGIN = 0x20000000, LENGTH = 256K
}
